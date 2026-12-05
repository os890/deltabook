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
package org.os890.deltabook.json;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import jakarta.json.Json;
import jakarta.json.stream.JsonGenerator;
import jakarta.json.stream.JsonGeneratorFactory;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.EntityDiff;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.Row;
import org.os890.deltabook.core.UpdatedRow;
import org.os890.deltabook.render.ReportContent;
import org.os890.deltabook.render.ReportRenderer;

/**
 * One JSON document ({@value #NAME}, {@code <base>.json}): the report's {@code name}, {@code outcome} and {@code full};
 * per entity with changes its {@code columns} and its {@code added}, {@code updated} and {@code removed} entries (an
 * entry: its {@code key} and its {@code values} by column; an updated one {@code old}, {@code new} and its {@code
 * changed} columns); the {@code errors}. Needs a Jakarta JSON Processing implementation.
 */
public class JsonRenderer implements ReportRenderer {

    /** The format's name. */
    public static final String NAME = "json";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Path> write(ReportContent report, Path directory, String baseName) {
        if (!report.hasContent()) {
            return List.of();
        }
        return List.of(ReportRenderer.writeFile(directory, baseName + ".json", out -> {
            // created when writing: without a JSON-P implementation only this format fails, not its loading
            JsonGeneratorFactory generators = Json.createGeneratorFactory(Map.of(JsonGenerator.PRETTY_PRINTING, true));
            try (JsonGenerator json = generators.createGenerator(out, java.nio.charset.StandardCharsets.UTF_8)) {
                json.writeStartObject()
                        .write("name", report.name())
                        .write("outcome", report.outcome())
                        .write("full", report.full())
                        .writeStartArray("entities");
                if (report.diff() != null) {
                    for (EntityDiff entity : report.diff().entities()) {
                        if (!entity.isEmpty()) {
                            entity(json, entity);
                        }
                    }
                }
                json.writeEnd().writeStartArray("errors");
                report.errors().forEach(error -> error(json, error));
                json.writeEnd().writeEnd();
            }
        }));
    }

    private static void entity(JsonGenerator json, EntityDiff entity) {
        json.writeStartObject().write("entity", entity.entity()).writeStartArray("columns");
        for (Column column : entity.columns()) {
            json.writeStartObject().write("name", column.name()).write("key", column.key()).writeEnd();
        }
        json.writeEnd().writeStartArray("added");
        entity.added().forEach(row -> row(json, entity.columns(), row));
        json.writeEnd().writeStartArray("updated");
        for (UpdatedRow row : entity.updated()) {
            json.writeStartObject().write("key", row.key().toString());
            values(json, "old", entity.columns(), row.oldValues());
            values(json, "new", entity.columns(), row.newValues());
            json.writeStartArray("changed");
            row.changedColumns().forEach(index -> json.write(entity.columns().get(index).name()));
            json.writeEnd().writeEnd();
        }
        json.writeEnd().writeStartArray("removed");
        entity.removed().forEach(row -> row(json, entity.columns(), row));
        json.writeEnd().writeEnd();
    }

    private static void row(JsonGenerator json, List<Column> columns, Row row) {
        json.writeStartObject().write("key", row.key().toString());
        values(json, "values", columns, row.values());
        json.writeEnd();
    }

    private static void values(JsonGenerator json, String name, List<Column> columns, List<String> values) {
        json.writeStartObject(name);
        for (int i = 0; i < columns.size(); i++) {
            json.write(columns.get(i).name(), values.get(i));
        }
        json.writeEnd();
    }

    private static void error(JsonGenerator json, ReportError error) {
        json.writeStartObject();
        optional(json, "entity", error.entity());
        optional(json, "key", error.key());
        optional(json, "field", error.field());
        json.write("message", error.message()).writeStartObject("details");
        error.details().forEach(json::write);
        json.writeEnd().writeEnd();
    }

    private static void optional(JsonGenerator json, String name, String value) {
        if (value != null) {
            json.write(name, value);
        }
    }
}
