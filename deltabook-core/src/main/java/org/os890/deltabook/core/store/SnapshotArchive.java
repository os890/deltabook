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

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import jakarta.json.stream.JsonGenerator;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.Row;
import org.os890.deltabook.core.RowCursor;
import org.os890.deltabook.core.SnapshotSource;
import org.os890.deltabook.core.TableSource;

/**
 * A snapshot saved in one file, to compare with later or elsewhere (another month, another environment): a zip of a
 * {@code manifest.json} (format, version, the tables with their columns and sizes) and one JSON file per table in the
 * format of the file store ({@code {"entity": …, "columns": […], "rows": [[…], …]}}, in key order). Written and read
 * as streams; needs a Jakarta JSON Processing implementation.
 */
public final class SnapshotArchive {

    /** The format of the manifest. */
    public static final String FORMAT = "deltabook-snapshot";

    /** The version of the format. */
    public static final int VERSION = 1;

    private static final String MANIFEST = "manifest.json";

    private SnapshotArchive() {}

    /** Saves the snapshot to the file (replaced if it exists; deleted again after a failure). */
    public static void save(SnapshotSource snapshot, Path file) {
        List<? extends TableSource> tables = snapshot.tables();
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(file)))) {
            Writer out = new OutputStreamWriter(zip, StandardCharsets.UTF_8);
            zip.putNextEntry(new ZipEntry(MANIFEST));
            try (JsonGenerator json = Json.createGenerator(JsonRows.open(out))) {
                json.writeStartObject().write("format", FORMAT).write("version", VERSION).writeStartArray("tables");
                for (int i = 0; i < tables.size(); i++) {
                    TableSource table = tables.get(i);
                    json.writeStartObject()
                            .write("entity", table.entity())
                            .write("file", entry(i))
                            .write("size", table.size())
                            .writeStartArray("columns");
                    JsonRows.writeColumns(json, table.columns());
                    json.writeEnd().writeEnd();
                }
                json.writeEnd().writeEnd();
            }
            zip.closeEntry();
            for (int i = 0; i < tables.size(); i++) {
                TableSource table = tables.get(i);
                zip.putNextEntry(new ZipEntry(entry(i)));
                try (RowCursor rows = table.cursor()) {
                    JsonRows.writeTable(out, table.entity(), table.columns(), values(rows));
                }
                zip.closeEntry();
            }
        } catch (IOException | RuntimeException e) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException suppressed) {
                e.addSuppressed(suppressed);
            }
            if (e instanceof IOException io) {
                throw new UncheckedIOException(io);
            }
            throw (RuntimeException) e;
        }
    }

    /**
     * The saved snapshot of the file, read as streams (closing it releases nothing: the file stays).
     *
     * @throws IllegalArgumentException when the file is no saved snapshot (of this version)
     */
    public static SnapshotSource load(Path file) {
        JsonObject manifest;
        try (ZipFile zip = new ZipFile(file.toFile())) {
            ZipEntry entry = zip.getEntry(MANIFEST);
            if (entry == null) {
                throw new IllegalArgumentException(file + " is no saved deltabook snapshot (no " + MANIFEST + ")");
            }
            try (JsonReader reader = Json.createReader(
                    new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8))) {
                manifest = reader.readObject();
            }
        } catch (ZipException e) {
            throw new IllegalArgumentException(file + " is no saved deltabook snapshot", e);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (!FORMAT.equals(manifest.getString("format", null)) || manifest.getInt("version", -1) != VERSION) {
            throw new IllegalArgumentException(file + " is no saved deltabook snapshot of version " + VERSION);
        }
        List<TableSource> tables = new ArrayList<>();
        for (JsonObject table : manifest.getJsonArray("tables").getValuesAs(JsonObject.class)) {
            List<Column> columns = table.getJsonArray("columns").getValuesAs(JsonObject.class).stream()
                    .map(column -> new Column(column.getString("name"), column.getBoolean("key")))
                    .toList();
            tables.add(new SavedTable(
                    file, table.getString("file"), table.getString("entity"), columns, table.getInt("size")));
        }
        List<TableSource> saved = List.copyOf(tables);
        return () -> saved;
    }

    private static String entry(int index) {
        return "table-" + index + ".json";
    }

    private static Iterator<List<String>> values(RowCursor rows) {
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return rows.hasNext();
            }

            @Override
            public List<String> next() {
                return rows.next().values();
            }
        };
    }

    /** A table of a saved snapshot: its rows read from its entry of the zip. */
    private record SavedTable(Path file, String entry, String entity, List<Column> columns, int size)
            implements TableSource {

        @Override
        public RowCursor cursor() {
            int keyColumns = (int) columns.stream().filter(Column::key).count();
            ZipFile zip;
            JsonRows.Reader reader;
            try {
                zip = new ZipFile(file.toFile());
                InputStream in = zip.getInputStream(zip.getEntry(entry));
                reader = new JsonRows.Reader(
                        new InputStreamReader(in, StandardCharsets.UTF_8), true, file + "!" + entry);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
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
                    try {
                        zip.close();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }
            };
        }
    }
}
