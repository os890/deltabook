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

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FilterWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import jakarta.json.Json;
import jakarta.json.stream.JsonGenerator;
import jakarta.json.stream.JsonParser;

import org.os890.deltabook.core.Column;

/**
 * The JSON files of stored snapshots (Jakarta JSON Processing, streaming): a table is {@code {"entity": …, "columns":
 * [{"name": …, "key": …}, …], "rows": [[text, …], …]}}, a sorted chunk is {@code [[text, …], …]}.
 */
final class JsonRows {

    private JsonRows() {}

    /** Writes a table file of the rows (in key order). */
    static void writeTable(Path file, String entity, List<Column> columns, Iterator<List<String>> rows) {
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            writeTable(writer, entity, columns, rows);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Writes a table of the rows (in key order) to the writer, which stays open. */
    static void writeTable(Writer out, String entity, List<Column> columns, Iterator<List<String>> rows) {
        try (JsonGenerator json = Json.createGenerator(open(out))) {
            json.writeStartObject().write("entity", entity).writeStartArray("columns");
            writeColumns(json, columns);
            json.writeEnd().writeStartArray("rows");
            rows.forEachRemaining(row -> writeRow(json, row));
            json.writeEnd().writeEnd();
        }
    }

    /** Writes the columns as objects of their name and whether they are key columns. */
    static void writeColumns(JsonGenerator json, List<Column> columns) {
        for (Column column : columns) {
            json.writeStartObject().write("name", column.name()).write("key", column.key()).writeEnd();
        }
    }

    /** The writer, its {@code close} only flushing (closing the generator must not close a zip stream). */
    static Writer open(Writer out) {
        return new FilterWriter(out) {
            @Override
            public void close() throws IOException {
                flush();
            }
        };
    }

    /** Writes a sorted chunk. */
    static void writeChunk(Path file, Iterable<List<String>> rows) {
        try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
                JsonGenerator json = Json.createGenerator(writer)) {
            json.writeStartArray();
            rows.forEach(row -> writeRow(json, row));
            json.writeEnd();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void writeRow(JsonGenerator json, List<String> row) {
        json.writeStartArray();
        row.forEach(json::write);
        json.writeEnd();
    }

    /** Reads the rows of a table file or a chunk, one after the other. */
    static final class Reader implements AutoCloseable {

        private final BufferedReader reader;

        private final JsonParser json;

        Reader(Path file, boolean table) {
            this(newReader(file), table, file.toString());
        }

        /** Reads from the reader (closed with this reader); the description names it in errors. */
        Reader(java.io.Reader source, boolean table, String description) {
            reader = source instanceof BufferedReader buffered ? buffered : new BufferedReader(source);
            json = Json.createParser(reader);
            if (table) {
                // to the start of "rows"
                while (json.hasNext()) {
                    JsonParser.Event event = json.next();
                    if (event == JsonParser.Event.KEY_NAME && json.getString().equals("rows")) {
                        json.next();
                        return;
                    }
                    if (event == JsonParser.Event.START_ARRAY) {
                        json.skipArray();
                    }
                }
                throw new IllegalStateException(description + " has no rows");
            }
            json.next();
        }

        private static java.io.Reader newReader(Path file) {
            try {
                return Files.newBufferedReader(file, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        /** The next row, or {@code null} after the last. */
        List<String> next() {
            JsonParser.Event event = json.next();
            if (event == JsonParser.Event.END_ARRAY) {
                return null;
            }
            List<String> row = new ArrayList<>();
            for (event = json.next(); event != JsonParser.Event.END_ARRAY; event = json.next()) {
                row.add(json.getString());
            }
            return row;
        }

        @Override
        public void close() {
            json.close();
            try {
                reader.close();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }
}
