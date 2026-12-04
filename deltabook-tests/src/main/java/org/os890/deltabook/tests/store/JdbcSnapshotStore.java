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
package org.os890.deltabook.tests.store;

import java.io.StringReader;
import java.io.StringWriter;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.TreeMap;
import java.util.UUID;
import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonString;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.Row;
import org.os890.deltabook.core.RowCursor;
import org.os890.deltabook.core.SnapshotSource;
import org.os890.deltabook.core.TableSource;
import org.os890.deltabook.core.spi.SnapshotStore;
import org.os890.deltabook.core.spi.SnapshotWriter;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.core.spi.TableWriter;

/**
 * A custom store, the example of the storage SPI ({@value #NAME}, registered with the {@code ServiceLoader}): the rows
 * in a database table (their texts as a JSON array), only the keys of a table in memory, sorted. The database is the
 * setting {@value #URL} (JDBC); every snapshot's rows are deleted when it is closed.
 */
public class JdbcSnapshotStore implements SnapshotStore {

    public static final String NAME = "jdbc";

    public static final String URL = "deltabook.snapshot.jdbc.url";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public SnapshotWriter begin(StoreSettings settings) {
        String url = settings.value(URL).orElseThrow(() -> new IllegalStateException(URL + " is missing"));
        String snapshot = UUID.randomUUID().toString();
        execute(url, "create table if not exists deltabook_rows"
                + " (snapshot varchar(36), tab int, id bigint, row_values clob,"
                + " primary key (snapshot, tab, id))");
        List<TableSource> tables = new ArrayList<>();
        return new SnapshotWriter() {
            @Override
            public TableWriter table(String entity, List<Column> columns) {
                int tab = tables.size();
                TreeMap<Key, Long> index = new TreeMap<>();
                Connection connection = connect(url);
                return new TableWriter() {
                    @Override
                    public void add(Row row) {
                        long id = index.size();
                        if (index.put(row.key(), id) != null) {
                            throw TableWriter.duplicateKey(entity, row.key());
                        }
                        try (PreparedStatement insert = connection.prepareStatement(
                                "insert into deltabook_rows (snapshot, tab, id, row_values) values (?, ?, ?, ?)")) {
                            insert.setString(1, snapshot);
                            insert.setInt(2, tab);
                            insert.setLong(3, id);
                            insert.setString(4, json(row.values()));
                            insert.executeUpdate();
                        } catch (SQLException e) {
                            throw new IllegalStateException(e);
                        }
                    }

                    @Override
                    public TableSource finish() {
                        close(connection);
                        TableSource table = new JdbcTable(url, snapshot, tab, entity, columns, index);
                        tables.add(table);
                        return table;
                    }
                };
            }

            @Override
            public SnapshotSource finish() {
                List<TableSource> finished = List.copyOf(tables);
                return new SnapshotSource() {
                    @Override
                    public List<TableSource> tables() {
                        return finished;
                    }

                    @Override
                    public void close() {
                        delete(url, snapshot);
                    }
                };
            }

            @Override
            public void abort() {
                delete(url, snapshot);
            }
        };
    }

    /** The rows of a table in key order: the sorted keys from memory, each row's texts from the database. */
    private record JdbcTable(
            String url, String snapshot, int tab, String entity, List<Column> columns, Map<Key, Long> index)
            implements TableSource {

        @Override
        public int size() {
            return index.size();
        }

        @Override
        public RowCursor cursor() {
            Connection connection = connect(url);
            Iterator<Map.Entry<Key, Long>> keys = index.entrySet().iterator();
            return new RowCursor() {
                @Override
                public boolean hasNext() {
                    return keys.hasNext();
                }

                @Override
                public Row next() {
                    if (!keys.hasNext()) {
                        throw new NoSuchElementException();
                    }
                    Map.Entry<Key, Long> key = keys.next();
                    try (PreparedStatement select = connection.prepareStatement(
                            "select row_values from deltabook_rows where snapshot = ? and tab = ? and id = ?")) {
                        select.setString(1, snapshot);
                        select.setInt(2, tab);
                        select.setLong(3, key.getValue());
                        try (ResultSet result = select.executeQuery()) {
                            result.next();
                            return new Row(key.getKey(), values(result.getString(1)));
                        }
                    } catch (SQLException e) {
                        throw new IllegalStateException(e);
                    }
                }

                @Override
                public void close() {
                    JdbcSnapshotStore.close(connection);
                }
            };
        }
    }

    /** The rows of all snapshots in the database (for the tests). */
    public static long rows(String url) {
        try (Connection connection = connect(url);
                Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery("select count(*) from deltabook_rows")) {
            result.next();
            return result.getLong(1);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String json(List<String> values) {
        JsonArrayBuilder array = Json.createArrayBuilder();
        values.forEach(array::add);
        StringWriter text = new StringWriter();
        Json.createWriter(text).writeArray(array.build());
        return text.toString();
    }

    private static List<String> values(String json) {
        JsonArray array = Json.createReader(new StringReader(json)).readArray();
        return array.getValuesAs(JsonString.class).stream().map(JsonString::getString).toList();
    }

    private static void delete(String url, String snapshot) {
        try (Connection connection = connect(url);
                PreparedStatement delete =
                        connection.prepareStatement("delete from deltabook_rows where snapshot = ?")) {
            delete.setString(1, snapshot);
            delete.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void execute(String url, String sql) {
        try (Connection connection = connect(url);
                Statement statement = connection.createStatement()) {
            statement.execute(sql);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Connection connect(String url) {
        try {
            return DriverManager.getConnection(url, "sa", "");
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void close(Connection connection) {
        try {
            connection.close();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }
}
