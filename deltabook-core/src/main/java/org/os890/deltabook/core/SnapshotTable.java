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

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * The snapshot rows of one entity: canonical values per key, in key order.
 *
 * @param entity the entity's report name
 * @param columns the columns, the key columns first
 * @param rows canonical values per key (one value per column)
 */
public record SnapshotTable(String entity, List<Column> columns, SortedMap<Key, List<String>> rows)
        implements TableSource {

    public SnapshotTable {
        Objects.requireNonNull(entity, "entity");
        columns = List.copyOf(columns);
        TreeMap<Key, List<String>> copy = new TreeMap<>();
        for (Map.Entry<Key, List<String>> row : rows.entrySet()) {
            if (row.getValue().size() != columns.size()) {
                throw new IllegalArgumentException(entity + " " + row.getKey() + ": "
                        + row.getValue().size() + " values for " + columns.size() + " columns");
            }
            copy.put(row.getKey(), List.copyOf(row.getValue()));
        }
        rows = Collections.unmodifiableSortedMap(copy);
    }

    @Override
    public int size() {
        return rows.size();
    }

    @Override
    public RowCursor cursor() {
        java.util.Iterator<Map.Entry<Key, List<String>>> entries = rows.entrySet().iterator();
        return new RowCursor() {
            @Override
            public boolean hasNext() {
                return entries.hasNext();
            }

            @Override
            public Row next() {
                Map.Entry<Key, List<String>> entry = entries.next();
                return new Row(entry.getKey(), entry.getValue());
            }

            @Override
            public void close() {}
        };
    }
}
