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
package org.os890.deltabook.core.store;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.Row;
import org.os890.deltabook.core.Snapshot;
import org.os890.deltabook.core.SnapshotSource;
import org.os890.deltabook.core.SnapshotTable;
import org.os890.deltabook.core.TableSource;
import org.os890.deltabook.core.spi.SnapshotStore;
import org.os890.deltabook.core.spi.SnapshotWriter;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.core.spi.TableWriter;

/** Every entry in memory (the default store, {@value #NAME}): a {@link Snapshot}. */
public class MemorySnapshotStore implements SnapshotStore {

    /** The store's name. */
    public static final String NAME = "memory";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public SnapshotWriter begin(StoreSettings settings) {
        List<SnapshotTable> tables = new ArrayList<>();
        return new SnapshotWriter() {
            @Override
            public TableWriter table(String entity, List<Column> columns) {
                TreeMap<Key, List<String>> rows = new TreeMap<>();
                return new TableWriter() {
                    @Override
                    public void add(Row row) {
                        if (rows.put(row.key(), row.values()) != null) {
                            throw TableWriter.duplicateKey(entity, row.key());
                        }
                    }

                    @Override
                    public TableSource finish() {
                        SnapshotTable table = new SnapshotTable(entity, columns, rows);
                        tables.add(table);
                        return table;
                    }
                };
            }

            @Override
            public SnapshotSource finish() {
                return new Snapshot(tables);
            }

            @Override
            public void abort() {
                tables.clear();
            }
        };
    }
}
