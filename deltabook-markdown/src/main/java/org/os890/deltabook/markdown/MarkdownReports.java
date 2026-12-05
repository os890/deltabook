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
package org.os890.deltabook.markdown;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.ColumnTags;
import org.os890.deltabook.core.EntityDiff;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.Row;
import org.os890.deltabook.core.RowCursor;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.core.SnapshotSource;
import org.os890.deltabook.core.TableSource;
import org.os890.deltabook.core.UpdatedRow;
import org.os890.deltabook.render.ExtraReport;
import org.os890.deltabook.render.ReportContent;
import org.os890.deltabook.render.ReportContributions;
import org.os890.deltabook.render.ReportSheet;
import org.os890.deltabook.render.ReportTable;

/**
 * The reports as Markdown, in the layout of the workbooks (module {@code deltabook-excel}): one text per report, one
 * table per sheet.
 *
 * <ul>
 *   <li>A diff report: a heading ({@code # <name>: added}), a table {@code contents} (sheet, entity, entries), then a
 *       section {@code ## <entity>} per entity with entries and a table of its columns; with {@link ColumnTags} the
 *       tags are its first row, in italics. The updated report has a leading column {@code row} ({@code old}/{@code
 *       new}) and the changed cells in bold.
 *   <li>The errors report: a section {@code ## errors} with a table of the columns {@code entity}, {@code key}, {@code
 *       field}, {@code message} and every detail name of the errors, in the order first seen.
 * </ul>
 *
 * <p>Cells are escaped ({@code \ | * _ ` <}), line breaks become {@code <br>}; nothing is cut.
 */
public final class MarkdownReports {

    private MarkdownReports() {}

    /**
     * Every report of the content that has entries ({@link ReportKind#hasContent}), with the sheets of the {@link
     * ReportContributions} in front (a section each, after the heading).
     */
    public static Map<ReportKind, String> render(ReportContent report) {
        Map<ReportKind, String> reports = new EnumMap<>(ReportKind.class);
        for (ReportKind kind : ReportKind.values()) {
            if (kind.hasContent(report.diff(), report.errors())) {
                reports.put(kind, text(kind, report.name(), report.diff(), report.errors(), report.tags(),
                        ReportContributions.leadingSheets(kind, report)));
            }
        }
        return reports;
    }

    /** The texts of the reports the {@link ReportContributions} add, by their ids (e.g. {@code overview}). */
    public static Map<String, String> renderExtra(ReportContent report) {
        Map<String, String> reports = new LinkedHashMap<>();
        ReportContributions.reports(report).forEach(extra -> reports.put(extra.id(), text(report.name(), extra)));
        return reports;
    }

    /** A report a contribution adds: a heading ({@code # <name>: <id>}) and a section per sheet. */
    public static String text(String name, ExtraReport report) {
        StringBuilder text = new StringBuilder("# ").append(cell(name)).append(": ").append(cell(report.id()))
                .append('\n');
        report.sheets().forEach(sheet -> section(text, sheet));
        return text.toString();
    }

    /**
     * Every report that has entries ({@link ReportKind#hasContent}).
     *
     * @param name the report's name, in the headings
     * @param diff the diff, or {@code null} (e.g. after a rollback)
     * @param tags the column tags, or {@code null} for none
     */
    public static Map<ReportKind, String> render(
            String name, SnapshotDiff diff, List<ReportError> errors, ColumnTags tags) {
        Map<ReportKind, String> reports = new EnumMap<>(ReportKind.class);
        for (ReportKind kind : ReportKind.values()) {
            if (kind.hasContent(diff, errors)) {
                reports.put(kind, text(kind, name, diff, errors, tags));
            }
        }
        return reports;
    }

    /**
     * One report (also an empty one).
     *
     * @param name the report's name, in the heading
     * @param diff the diff (required for added, updated and removed)
     * @param tags the column tags, or {@code null} for none
     */
    public static String text(
            ReportKind kind, String name, SnapshotDiff diff, List<ReportError> errors, ColumnTags tags) {
        return text(kind, name, diff, errors, tags, List.of());
    }

    private static String text(
            ReportKind kind,
            String name,
            SnapshotDiff diff,
            List<ReportError> errors,
            ColumnTags tags,
            List<ReportSheet> leading) {
        if (kind != ReportKind.ERRORS && diff == null) {
            throw new IllegalArgumentException("the " + kind.id() + " report needs a diff");
        }
        StringBuilder text = new StringBuilder("# ").append(cell(name)).append(": ").append(kind.id()).append('\n');
        leading.forEach(sheet -> section(text, sheet));
        switch (kind) {
            case ADDED -> rows(text, diff, tags, EntityDiff::added);
            case REMOVED -> rows(text, diff, tags, EntityDiff::removed);
            case UPDATED -> updated(text, diff, tags);
            case ERRORS -> errors(text, errors);
        }
        return text.toString();
    }

    /**
     * Writes the full report of a snapshot (the layout of the added report: every entry of the entities the filter
     * includes, after the sheets of the {@link ReportContributions}) straight from its tables, as a stream: with a
     * stored snapshot, memory stays low however many entries there are. The writer is not closed.
     *
     * @param tags the column tags, or {@code null} for none
     * @throws UncheckedIOException when the writer fails
     */
    public static void writeFull(
            String name, SnapshotSource snapshot, EntityFilter filter, ColumnTags tags, Writer out) {
        try {
            StringBuilder text = new StringBuilder("# ").append(cell(name)).append(": ")
                    .append(ReportKind.ADDED.id()).append('\n');
            ReportContributions.leadingSheetsOfFull(name, snapshot, filter).forEach(sheet -> section(text, sheet));
            text.append("\n## contents\n\n| sheet | entity | entries |\n|---|---|---|\n");
            List<? extends TableSource> tables = snapshot.tables().stream()
                    .filter(table -> filter.includes(table.entity()) && table.size() > 0)
                    .toList();
            for (TableSource table : tables) {
                line(text, List.of(cell(table.entity()), cell(table.entity()), Integer.toString(table.size())));
            }
            out.write(text.toString());
            for (TableSource table : tables) {
                StringBuilder header = new StringBuilder();
                header(header, table.entity(), table.columns(), tags, null);
                out.write(header.toString());
                try (RowCursor rows = table.cursor()) {
                    while (rows.hasNext()) {
                        StringBuilder row = new StringBuilder();
                        line(row, rows.next().values().stream().map(MarkdownReports::cell).toList());
                        out.write(row.toString());
                    }
                }
            }
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void rows(
            StringBuilder text, SnapshotDiff diff, ColumnTags tags, Function<EntityDiff, List<Row>> rowsOf) {
        contents(text, diff, entity -> rowsOf.apply(entity).size());
        for (EntityDiff entity : diff.entities()) {
            List<Row> rows = rowsOf.apply(entity);
            if (rows.isEmpty()) {
                continue;
            }
            header(text, entity.entity(), entity.columns(), tags, null);
            for (Row row : rows) {
                line(text, row.values().stream().map(MarkdownReports::cell).toList());
            }
        }
    }

    private static void updated(StringBuilder text, SnapshotDiff diff, ColumnTags tags) {
        contents(text, diff, entity -> entity.updated().size());
        for (EntityDiff entity : diff.entities()) {
            if (entity.updated().isEmpty()) {
                continue;
            }
            header(text, entity.entity(), entity.columns(), tags, "row");
            for (UpdatedRow row : entity.updated()) {
                line(text, highlighted("old", row.oldValues(), row.changedColumns()));
                line(text, highlighted("new", row.newValues(), row.changedColumns()));
            }
        }
    }

    private static void errors(StringBuilder text, List<ReportError> errors) {
        Set<String> details = new LinkedHashSet<>();
        errors.forEach(error -> details.addAll(error.details().keySet()));
        List<String> names = new ArrayList<>(List.of("entity", "key", "field", "message"));
        names.addAll(details);
        text.append("\n## errors\n\n");
        line(text, names.stream().map(MarkdownReports::cell).toList());
        separator(text, names.size());
        for (ReportError error : errors) {
            List<String> values = new ArrayList<>();
            values.add(cell(orEmpty(error.entity())));
            values.add(cell(orEmpty(error.key())));
            values.add(cell(orEmpty(error.field())));
            values.add(cell(error.message()));
            details.forEach(detail -> values.add(cell(error.details().getOrDefault(detail, ""))));
            line(text, values);
        }
    }

    /** A sheet a contribution adds: a section ({@code ## <name>}) with its tables, each after its title in bold. */
    private static void section(StringBuilder text, ReportSheet sheet) {
        text.append("\n## ").append(cell(sheet.name())).append('\n');
        for (ReportTable table : sheet.tables()) {
            text.append('\n');
            if (!table.title().isEmpty()) {
                text.append("**").append(cell(table.title())).append("**\n\n");
            }
            line(text, table.columns().stream().map(MarkdownReports::cell).toList());
            separator(text, table.columns().size());
            table.rows().forEach(row -> line(text, row.stream().map(MarkdownReports::cell).toList()));
        }
    }

    /** The table {@code contents}: every entity with entries and their number. */
    private static void contents(StringBuilder text, SnapshotDiff diff, Function<EntityDiff, Integer> entries) {
        text.append("\n## contents\n\n| sheet | entity | entries |\n|---|---|---|\n");
        for (EntityDiff entity : diff.entities()) {
            int count = entries.apply(entity);
            if (count > 0) {
                line(text, List.of(cell(entity.entity()), cell(entity.entity()), Integer.toString(count)));
            }
        }
    }

    /** An entity's section heading, its header row and, with tags, a row of the tags. */
    private static void header(
            StringBuilder text, String entity, List<Column> columns, ColumnTags tags, String leading) {
        text.append("\n## ").append(cell(entity)).append("\n\n");
        List<String> names = new ArrayList<>();
        List<String> tagRow = new ArrayList<>();
        if (leading != null) {
            names.add(leading);
            tagRow.add("");
        }
        for (Column column : columns) {
            names.add(cell(column.name()));
            String tag = tags == null ? null : tags.tagOf(entity, column.name());
            tagRow.add(tag == null || tag.isEmpty() ? "" : "*" + cell(tag) + "*");
        }
        line(text, names);
        separator(text, names.size());
        if (tags != null) {
            line(text, tagRow);
        }
    }

    /** A row of an updated entry: the leading {@code old}/{@code new}, the changed cells in bold. */
    private static List<String> highlighted(String which, List<String> values, List<Integer> changed) {
        List<String> cells = new ArrayList<>();
        cells.add(which);
        for (int i = 0; i < values.size(); i++) {
            String value = cell(values.get(i));
            cells.add(changed.contains(i) && !value.isEmpty() ? "**" + value + "**" : value);
        }
        return cells;
    }

    private static void line(StringBuilder text, List<String> cells) {
        text.append("| ").append(String.join(" | ", cells)).append(" |\n");
    }

    private static void separator(StringBuilder text, int columns) {
        text.append("|").append("---|".repeat(columns)).append('\n');
    }

    /** The text as the content of a table cell: Markdown characters escaped, line breaks as {@code <br>}. */
    static String cell(String value) {
        StringBuilder escaped = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\', '|', '*', '_', '`', '<' -> escaped.append('\\').append(c);
                case '\r' -> {
                    // dropped: a line break is \n or \r\n
                }
                case '\n' -> escaped.append("<br>");
                default -> escaped.append(c);
            }
        }
        return escaped.toString();
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }
}
