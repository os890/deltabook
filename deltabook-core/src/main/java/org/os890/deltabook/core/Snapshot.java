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

import java.util.List;
import java.util.stream.Stream;

/**
 * The entries of the reported entities at one moment, in memory, in table order and key order. Holds only text, no
 * entity.
 *
 * @param tables one table per reported entity (that the filter did not skip), in the model's order
 */
public record Snapshot(List<SnapshotTable> tables) implements SnapshotSource {

    /** No table: the "before" of a full report, in which every entry is added. */
    public static final Snapshot EMPTY = new Snapshot(List.of());

    public Snapshot {
        tables = List.copyOf(tables);
    }

    /**
     * One text line per entry: {@code Entity|key|value|…}; a backslash, a {@code |} and line breaks inside a value are
     * escaped (handy for tests and logs).
     */
    public Stream<String> lines() {
        return tables.stream()
                .flatMap(table -> table.rows().entrySet().stream()
                        .map(row -> table.entity() + "|" + row.getKey() + "|"
                                + String.join(
                                        "|",
                                        row.getValue().stream()
                                                .map(Snapshot::escape)
                                                .toList())));
    }

    static String escape(String value) {
        return value.replace("\\", "\\\\")
                .replace("|", "\\|")
                .replace("\r", "\\r")
                .replace("\n", "\\n");
    }
}
