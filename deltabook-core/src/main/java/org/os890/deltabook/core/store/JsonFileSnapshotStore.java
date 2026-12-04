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

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.PriorityQueue;
import java.util.TreeMap;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.Row;
import org.os890.deltabook.core.SnapshotSource;
import org.os890.deltabook.core.TableSource;
import org.os890.deltabook.core.spi.SnapshotStore;
import org.os890.deltabook.core.spi.SnapshotWriter;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.core.spi.TableWriter;

/**
 * Streams snapshots to JSON files ({@value #NAME}), to keep memory low: each table is sorted in chunks of at most
 * {@value #CHUNK_ROWS} entries (the only entries in memory), the chunks are merged into one sorted JSON file per table,
 * and the diff reads the files as streams. Every snapshot gets a directory of its own in {@value #DIRECTORY} (default:
 * {@code java.io.tmpdir}), deleted when the snapshot is closed. Needs a Jakarta JSON Processing implementation.
 */
public class JsonFileSnapshotStore implements SnapshotStore {

    /** The store's name. */
    public static final String NAME = "file";

    /** The setting of the directory (default: {@code java.io.tmpdir}). */
    public static final String DIRECTORY = "deltabook.snapshot.directory";

    /** The setting of the entries per sorted chunk (default: {@value #DEFAULT_CHUNK_ROWS}). */
    public static final String CHUNK_ROWS = "deltabook.snapshot.chunk-rows";

    /** The entries per sorted chunk by default. */
    public static final int DEFAULT_CHUNK_ROWS = 10_000;

    @Override
    public String name() {
        return NAME;
    }

    /** The settings of this store: the directory and the entries per chunk. */
    public static StoreSettings settings(Path directory, int chunkRows) {
        return StoreSettings.of(Map.of(StoreSettings.STORE, NAME, DIRECTORY, directory, CHUNK_ROWS, chunkRows));
    }

    @Override
    public SnapshotWriter begin(StoreSettings settings) {
        Path parent = settings.value(DIRECTORY)
                .map(Path::of)
                .orElseGet(() -> Path.of(System.getProperty("java.io.tmpdir")));
        int chunkRows = settings.intValue(CHUNK_ROWS, DEFAULT_CHUNK_ROWS);
        if (chunkRows < 1) {
            throw new IllegalArgumentException(CHUNK_ROWS + " must be at least 1, not " + chunkRows);
        }
        Path directory;
        try {
            Files.createDirectories(parent);
            directory = Files.createTempDirectory(parent, "deltabook-");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<JsonFileTable> tables = new ArrayList<>();
        return new SnapshotWriter() {
            @Override
            public TableWriter table(String entity, List<Column> columns) {
                return new SortingWriter(entity, columns, directory, "table-" + tables.size(), chunkRows, tables);
            }

            @Override
            public SnapshotSource finish() {
                return new JsonFileSnapshot(directory, tables);
            }

            @Override
            public void abort() {
                JsonFileSnapshot.delete(directory);
            }
        };
    }

    /** An external sort: sorted chunks of at most {@code chunkRows} entries, merged into the table's file. */
    private static final class SortingWriter implements TableWriter {

        private final String entity;

        private final List<Column> columns;

        private final int keyColumns;

        private final Path directory;

        private final String name;

        private final int chunkRows;

        private final List<JsonFileTable> tables;

        private final List<Path> chunks = new ArrayList<>();

        private TreeMap<Key, List<String>> chunk = new TreeMap<>();

        private int size;

        SortingWriter(
                String entity,
                List<Column> columns,
                Path directory,
                String name,
                int chunkRows,
                List<JsonFileTable> tables) {
            this.entity = entity;
            this.columns = List.copyOf(columns);
            this.keyColumns = JsonFileTable.keyColumns(columns);
            this.directory = directory;
            this.name = name;
            this.chunkRows = chunkRows;
            this.tables = tables;
        }

        @Override
        public void add(Row row) {
            if (chunk.put(row.key(), row.values()) != null) {
                throw TableWriter.duplicateKey(entity, row.key());
            }
            size++;
            if (chunk.size() >= chunkRows) {
                writeChunk();
            }
        }

        private void writeChunk() {
            Path file = directory.resolve(name + "-chunk-" + chunks.size() + ".json");
            JsonRows.writeChunk(file, chunk.values());
            chunks.add(file);
            chunk = new TreeMap<>();
        }

        @Override
        public TableSource finish() {
            Path file = directory.resolve(name + ".json");
            if (chunks.isEmpty()) {
                JsonRows.writeTable(file, entity, columns, chunk.values().iterator());
            } else {
                if (!chunk.isEmpty()) {
                    writeChunk();
                }
                try (Merge merge = new Merge(chunks)) {
                    JsonRows.writeTable(file, entity, columns, merge);
                }
                for (Path used : chunks) {
                    try {
                        Files.deleteIfExists(used);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }
            }
            chunk = null;
            JsonFileTable table = new JsonFileTable(entity, columns, file, size);
            tables.add(table);
            return table;
        }

        /** The rows of the sorted chunks in key order; a key in two chunks is a duplicate. */
        private final class Merge implements Iterator<List<String>>, AutoCloseable {

            private record Head(Key key, List<String> values, JsonRows.Reader reader) {}

            private final PriorityQueue<Head> heads = new PriorityQueue<>((a, b) -> a.key().compareTo(b.key()));

            private final List<JsonRows.Reader> readers = new ArrayList<>();

            private Key last;

            Merge(List<Path> files) {
                for (Path file : files) {
                    JsonRows.Reader reader = new JsonRows.Reader(file, false);
                    readers.add(reader);
                    advance(reader);
                }
            }

            private void advance(JsonRows.Reader reader) {
                List<String> values = reader.next();
                if (values != null) {
                    heads.add(new Head(Key.of(values.subList(0, keyColumns)), values, reader));
                }
            }

            @Override
            public boolean hasNext() {
                return !heads.isEmpty();
            }

            @Override
            public List<String> next() {
                Head head = heads.poll();
                if (head == null) {
                    throw new NoSuchElementException();
                }
                if (head.key().equals(last)) {
                    throw TableWriter.duplicateKey(entity, head.key());
                }
                last = head.key();
                advance(head.reader());
                return head.values();
            }

            @Override
            public void close() {
                readers.forEach(JsonRows.Reader::close);
            }
        }
    }
}
