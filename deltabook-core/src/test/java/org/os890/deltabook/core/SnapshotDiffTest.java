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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

class SnapshotDiffTest {

    private static final List<Column> COLUMNS = List.of(new Column("id", true), new Column("name", false));

    @Test
    void addedUpdatedAndRemovedPerEntity() {
        Snapshot before = new Snapshot(List.of(
                table("A", Map.of("1", "one", "2", "two", "3", "three")), table("Gone", Map.of("1", "x"))));
        Snapshot after =
                new Snapshot(List.of(table("A", Map.of("1", "one", "2", "TWO", "4", "four")), table("New", Map.of())));

        SnapshotDiff diff = SnapshotDiff.of(before, after);

        assertThat(diff.counts())
                .containsExactly(
                        new SnapshotDiff.Counts("A", 1, 1, 1),
                        new SnapshotDiff.Counts("New", 0, 0, 0),
                        new SnapshotDiff.Counts("Gone", 0, 0, 1));
        EntityDiff a = diff.entity("A").orElseThrow();
        assertThat(a.added()).containsExactly(new Row(Key.of("4"), List.of("4", "four")));
        assertThat(a.removed()).containsExactly(new Row(Key.of("3"), List.of("3", "three")));
        assertThat(a.updated())
                .containsExactly(new UpdatedRow(Key.of("2"), List.of("2", "two"), List.of("2", "TWO"), List.of(1)));
        assertThat(diff.isEmpty()).isFalse();
        assertThat(diff.hasAdded()).isTrue();
        assertThat(diff.hasUpdated()).isTrue();
        assertThat(diff.hasRemoved()).isTrue();
    }

    @Test
    void aStableText() {
        Snapshot before = new Snapshot(List.of(table("A", Map.of("1", "one", "2", "two", "3", "three"))));
        Snapshot after = new Snapshot(List.of(table("A", Map.of("1", "one", "2", "TWO", "10", "ten"))));

        assertThat(SnapshotDiff.of(before, after).toText())
                .isEqualTo("""
                        A: 1 added, 1 updated, 1 removed
                          + 10: id=10, name=ten
                          ~ 2: name two -> TWO
                          - 3: id=3, name=three""");
        assertThat(SnapshotDiff.of(before, before).toText()).isEqualTo("no changes");
    }

    @Test
    void equalSnapshotsHaveNoDiff() {
        Snapshot snapshot = new Snapshot(List.of(table("A", Map.of("1", "one"))));
        assertThat(SnapshotDiff.of(snapshot, snapshot).isEmpty()).isTrue();
    }

    @Test
    void columnsMustMatch() {
        Snapshot before = new Snapshot(List.of(table("A", Map.of())));
        Snapshot after =
                new Snapshot(List.of(new SnapshotTable("A", List.of(new Column("id", true)), new TreeMap<>())));
        assertThatThrownBy(() -> SnapshotDiff.of(before, after)).isInstanceOf(IllegalArgumentException.class);
    }

    private static SnapshotTable table(String entity, Map<String, String> names) {
        TreeMap<Key, List<String>> rows = new TreeMap<>();
        names.forEach((id, name) -> rows.put(Key.of(id), List.of(id, name)));
        return new SnapshotTable(entity, COLUMNS, rows);
    }
}
