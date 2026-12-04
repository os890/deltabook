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

import java.nio.file.Path;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.Row;
import org.os890.deltabook.core.RowCursor;
import org.os890.deltabook.core.TableSource;

/**
 * The entries of one entity, stored in a JSON file in key order; read as a stream.
 *
 * @param entity the entity's report name
 * @param columns the columns, the key columns first
 * @param file the JSON file
 * @param size the number of entries
 */
public record JsonFileTable(String entity, List<Column> columns, Path file, int size) implements TableSource {

    public JsonFileTable {
        Objects.requireNonNull(entity, "entity");
        columns = List.copyOf(columns);
        Objects.requireNonNull(file, "file");
    }

    @Override
    public RowCursor cursor() {
        int keyColumns = keyColumns(columns);
        JsonRows.Reader reader = new JsonRows.Reader(file, true);
        return new RowCursor() {
            private List<String> next = reader.next();

            @Override
            public boolean hasNext() {
                return next != null;
            }

            @Override
            public Row next() {
                if (next == null) {
                    throw new NoSuchElementException();
                }
                List<String> values = next;
                next = reader.next();
                return new Row(Key.of(values.subList(0, keyColumns)), values);
            }

            @Override
            public void close() {
                reader.close();
            }
        };
    }

    static int keyColumns(List<Column> columns) {
        return (int) columns.stream().filter(Column::key).count();
    }
}
