/*
 * Copyright 2026 os890
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.os890.deltabook.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.os890.deltabook.core.spi.TableWriter;

/**
 * The difference of two snapshots per entity: added (only after), removed (only before), updated (both, different
 * values).
 *
 * @param entities one diff per entity, in the order of the snapshots
 */
public record SnapshotDiff(List<EntityDiff> entities) {

    /** Added, updated and removed entries of one entity. */
    public record Counts(String entity, int added, int updated, int removed) {}

    public SnapshotDiff {
        entities = List.copyOf(entities);
    }

    /**
     * Compares two snapshots (in memory or stored); an entity missing in one snapshot counts as empty there. The tables
     * are merged in key order, so a stored snapshot is read as a stream, never as a whole.
     *
     * @throws IllegalArgumentException when an entity has different columns in the two snapshots
     */
    public static SnapshotDiff of(SnapshotSource before, SnapshotSource after) {
        return of(before, after, EntityFilter.ALL);
    }

    /**
     * Compares the tables of the entities the filter includes; the other tables are not read.
     *
     * @throws IllegalArgumentException when an entity has different columns in the two snapshots
     */
    public static SnapshotDiff of(SnapshotSource before, SnapshotSource after, EntityFilter filter) {
        Map<String, TableSource> beforeTables = new LinkedHashMap<>();
        before.tables().stream()
                .filter(table -> filter.includes(table.entity()))
                .forEach(table -> beforeTables.put(table.entity(), table));
        List<EntityDiff> diffs = new ArrayList<>();
        for (TableSource afterTable : after.tables()) {
            if (!filter.includes(afterTable.entity())) {
                continue;
            }
            TableSource beforeTable = beforeTables.remove(afterTable.entity());
            if (beforeTable != null && !beforeTable.columns().equals(afterTable.columns())) {
                throw new IllegalArgumentException(afterTable.entity() + ": the columns differ between the snapshots: "
                        + names(beforeTable.columns()) + " / " + names(afterTable.columns()));
            }
            diffs.add(diff(afterTable.entity(), afterTable.columns(), beforeTable, afterTable));
        }
        beforeTables.values().forEach(table -> diffs.add(diff(table.entity(), table.columns(), table, null)));
        return new SnapshotDiff(diffs);
    }

    /** Merges the two tables (either may be missing) in key order. */
    private static EntityDiff diff(String entity, List<Column> columns, TableSource before, TableSource after) {
        List<Row> added = new ArrayList<>();
        List<Row> removed = new ArrayList<>();
        List<UpdatedRow> updated = new ArrayList<>();
        int entriesBefore = 0;
        int entriesAfter = 0;
        try (RowCursor old = checked(entity, before == null ? EMPTY.cursor() : before.cursor());
                RowCursor current = checked(entity, after == null ? EMPTY.cursor() : after.cursor())) {
            Row oldRow = next(old);
            Row newRow = next(current);
            while (oldRow != null || newRow != null) {
                int order = oldRow == null ? 1 : newRow == null ? -1 : oldRow.key().compareTo(newRow.key());
                if (order < 0) {
                    entriesBefore++;
                    removed.add(oldRow);
                    oldRow = next(old);
                } else if (order > 0) {
                    entriesAfter++;
                    added.add(newRow);
                    newRow = next(current);
                } else {
                    entriesBefore++;
                    entriesAfter++;
                    if (!oldRow.values().equals(newRow.values())) {
                        List<Integer> changed = new ArrayList<>();
                        for (int i = 0; i < newRow.values().size(); i++) {
                            if (!newRow.values().get(i).equals(oldRow.values().get(i))) {
                                changed.add(i);
                            }
                        }
                        updated.add(new UpdatedRow(newRow.key(), oldRow.values(), newRow.values(), changed));
                    }
                    oldRow = next(old);
                    newRow = next(current);
                }
            }
        }
        return new EntityDiff(entity, columns, added, removed, updated, entriesBefore, entriesAfter);
    }

    private static List<String> names(List<Column> columns) {
        return columns.stream().map(Column::name).toList();
    }

    private static Row next(RowCursor cursor) {
        return cursor.hasNext() ? cursor.next() : null;
    }

    /** The cursor, failing on two entries with the same key or keys out of order (a store's contract). */
    private static RowCursor checked(String entity, RowCursor cursor) {
        return new RowCursor() {
            private Key last;

            @Override
            public boolean hasNext() {
                return cursor.hasNext();
            }

            @Override
            public Row next() {
                Row row = cursor.next();
                if (last != null) {
                    int order = last.compareTo(row.key());
                    if (order == 0) {
                        throw TableWriter.duplicateKey(entity, row.key());
                    }
                    if (order > 0) {
                        throw new IllegalStateException(entity + ": the snapshot store returned " + row.key()
                                + " after " + last + ", not in key order");
                    }
                }
                last = row.key();
                return row;
            }

            @Override
            public void close() {
                cursor.close();
            }
        };
    }

    private static final SnapshotTable EMPTY = new SnapshotTable("", List.of(), new java.util.TreeMap<>());

    /**
     * The full diff of a snapshot: compared with an empty snapshot, every entry is added (a full report of what is in
     * the database).
     */
    public static SnapshotDiff full(SnapshotSource snapshot) {
        return of(Snapshot.EMPTY, snapshot, EntityFilter.ALL);
    }

    /** The full diff of the entities the filter includes. */
    public static SnapshotDiff full(SnapshotSource snapshot, EntityFilter filter) {
        return of(Snapshot.EMPTY, snapshot, filter);
    }

    /** The diff of the entities the filter includes. */
    public SnapshotDiff filter(EntityFilter filter) {
        return new SnapshotDiff(entities.stream().filter(diff -> filter.includes(diff.entity())).toList());
    }

    /** True when nothing changed. */
    public boolean isEmpty() {
        return entities.stream().allMatch(EntityDiff::isEmpty);
    }

    /** True when at least one entity has added entries. */
    public boolean hasAdded() {
        return entities.stream().anyMatch(diff -> !diff.added().isEmpty());
    }

    /** True when at least one entity has updated entries. */
    public boolean hasUpdated() {
        return entities.stream().anyMatch(diff -> !diff.updated().isEmpty());
    }

    /** True when at least one entity has removed entries. */
    public boolean hasRemoved() {
        return entities.stream().anyMatch(diff -> !diff.removed().isEmpty());
    }

    /** The diff of the entity with the given report name, if the snapshots had it. */
    public java.util.Optional<EntityDiff> entity(String name) {
        return entities.stream().filter(diff -> diff.entity().equals(name)).findFirst();
    }

    /**
     * The diff as stable text (for logs and golden-text tests): per entity with changes a line {@code Entity: 1 added,
     * 1 updated, 1 removed} (only the kinds with entries), then one line per entry in key order: {@code + key:
     * column=value, …} (added), {@code ~ key: column old -> new, …} (updated, only the changed columns),
     * {@code - key: column=value, …} (removed); {@code no changes} for an empty diff.
     */
    public String toText() {
        if (isEmpty()) {
            return "no changes";
        }
        StringBuilder text = new StringBuilder();
        for (EntityDiff entity : entities) {
            if (entity.isEmpty()) {
                continue;
            }
            List<String> counts = new ArrayList<>();
            if (!entity.added().isEmpty()) {
                counts.add(entity.added().size() + " added");
            }
            if (!entity.updated().isEmpty()) {
                counts.add(entity.updated().size() + " updated");
            }
            if (!entity.removed().isEmpty()) {
                counts.add(entity.removed().size() + " removed");
            }
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append(entity.entity()).append(": ").append(String.join(", ", counts));
            entity.added().forEach(row ->
                    text.append("\n  + ").append(row.key()).append(": ").append(values(entity, row)));
            for (UpdatedRow row : entity.updated()) {
                List<String> changes = new ArrayList<>();
                for (int column : row.changedColumns()) {
                    changes.add(entity.columns().get(column).name() + " " + row.oldValues().get(column) + " -> "
                            + row.newValues().get(column));
                }
                text.append("\n  ~ ").append(row.key()).append(": ").append(String.join(", ", changes));
            }
            entity.removed().forEach(row ->
                    text.append("\n  - ").append(row.key()).append(": ").append(values(entity, row)));
        }
        return text.toString();
    }

    private static String values(EntityDiff entity, Row row) {
        List<String> values = new ArrayList<>();
        for (int i = 0; i < row.values().size(); i++) {
            values.add(entity.columns().get(i).name() + "=" + row.values().get(i));
        }
        return String.join(", ", values);
    }

    /** Counts per entity, in entity order. */
    public List<Counts> counts() {
        return entities.stream()
                .map(diff -> new Counts(
                        diff.entity(),
                        diff.added().size(),
                        diff.updated().size(),
                        diff.removed().size()))
                .toList();
    }
}
