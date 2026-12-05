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
package org.os890.deltabook.excel;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.ColumnTags;
import org.os890.deltabook.core.EntityDiff;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.ReportKind;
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
 * Writes the reports with POI's streaming workbook ({@value #WINDOW} rows per sheet in memory, the rest in a temporary
 * file that is deleted afterwards).
 *
 * <ul>
 *   <li>A diff report: a first sheet {@code contents} (sheet, entity, entries), then one sheet per entity with entries,
 *       with a bold, frozen header row of the column names (key columns grey) and, with {@link ColumnTags}, a second
 *       one of the tags. The updated report has a leading column {@code row} ({@code old}/{@code new}) and highlights
 *       the changed cells.
 *   <li>The errors report: one sheet {@code errors} with the columns {@code entity}, {@code key}, {@code field}, {@code
 *       message} and every detail name of the errors, in the order first seen.
 * </ul>
 */
public final class ExcelReports {

    /** The characters an Excel cell holds at most. */
    static final int MAX_CELL_TEXT = 32_767;

    /** Rows kept in memory per sheet; the rest is flushed to a temporary file. */
    static final int WINDOW = 100;

    private ExcelReports() {}

    /**
     * Every workbook of the content that has entries, e.g. of a {@code ChangeReport}'s {@code content()}, with the
     * sheets of the {@link ReportContributions} in front.
     */
    public static Map<ReportKind, byte[]> render(ReportContent report) {
        Map<ReportKind, byte[]> reports = new EnumMap<>(ReportKind.class);
        for (ReportKind kind : ReportKind.values()) {
            if (kind.hasContent(report.diff(), report.errors())) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                write(kind, report, out);
                reports.put(kind, out.toByteArray());
            }
        }
        return reports;
    }

    /**
     * Writes one workbook of the content (also an empty one), with the sheets of the {@link ReportContributions} in
     * front when it has entries; the stream is not closed.
     */
    public static void write(ReportKind kind, ReportContent report, OutputStream out) {
        List<ReportSheet> leading = kind.hasContent(report.diff(), report.errors())
                ? ReportContributions.leadingSheets(kind, report)
                : List.of();
        write(kind, report.diff(), report.errors(), report.tags(), leading, out);
    }

    /** The workbooks of the reports the {@link ReportContributions} add, by their ids (e.g. {@code overview}). */
    public static Map<String, byte[]> renderExtra(ReportContent report) {
        Map<String, byte[]> reports = new LinkedHashMap<>();
        for (ExtraReport extra : ReportContributions.reports(report)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            write(extra, out);
            reports.put(extra.id(), out.toByteArray());
        }
        return reports;
    }

    /** Writes a report a contribution adds, a sheet per sheet; the stream is not closed. */
    public static void write(ExtraReport report, OutputStream out) {
        write(out, workbook -> {
            Styles styles = new Styles(workbook);
            SheetNames names = new SheetNames();
            report.sheets().forEach(sheet -> contributed(workbook, names, styles, sheet));
        });
    }

    /**
     * Every report that has entries ({@link ReportKind#hasContent}): added, updated and removed of the diff (none
     * without a diff), errors of the errors.
     *
     * @param diff the diff, or {@code null} (e.g. after a rollback)
     * @param tags the second header row, or {@code null} for none
     */
    public static Map<ReportKind, byte[]> render(SnapshotDiff diff, List<ReportError> errors, ColumnTags tags) {
        Map<ReportKind, byte[]> reports = new EnumMap<>(ReportKind.class);
        for (ReportKind kind : ReportKind.values()) {
            if (kind.hasContent(diff, errors)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                write(kind, diff, errors, tags, out);
                reports.put(kind, out.toByteArray());
            }
        }
        return reports;
    }

    /**
     * Writes one report to the stream (also an empty one); the stream is not closed.
     *
     * @param diff the diff (required for added, updated and removed)
     * @param tags the second header row, or {@code null} for none
     */
    public static void write(
            ReportKind kind, SnapshotDiff diff, List<ReportError> errors, ColumnTags tags, OutputStream out) {
        write(kind, diff, errors, tags, List.of(), out);
    }

    private static void write(
            ReportKind kind,
            SnapshotDiff diff,
            List<ReportError> errors,
            ColumnTags tags,
            List<ReportSheet> leading,
            OutputStream out) {
        if (kind != ReportKind.ERRORS && diff == null) {
            throw new IllegalArgumentException("the " + kind.id() + " report needs a diff");
        }
        write(out, workbook -> {
            Styles styles = new Styles(workbook);
            SheetNames names = new SheetNames();
            leading.forEach(sheet -> contributed(workbook, names, styles, sheet));
            switch (kind) {
                case ADDED -> rows(workbook, names, styles, diff, tags, EntityDiff::added);
                case REMOVED -> rows(workbook, names, styles, diff, tags, EntityDiff::removed);
                case UPDATED -> updated(workbook, names, styles, diff, tags);
                case ERRORS -> errors(workbook, names, styles, errors);
            }
        });
    }

    /** The added report (also when empty), without column tags. */
    public static byte[] added(SnapshotDiff diff) {
        return bytes(ReportKind.ADDED, diff, List.of());
    }

    /** The updated report (also when empty), without column tags. */
    public static byte[] updated(SnapshotDiff diff) {
        return bytes(ReportKind.UPDATED, diff, List.of());
    }

    /** The removed report (also when empty), without column tags. */
    public static byte[] removed(SnapshotDiff diff) {
        return bytes(ReportKind.REMOVED, diff, List.of());
    }

    /** The errors report (also when empty). */
    public static byte[] errors(List<ReportError> errors) {
        return bytes(ReportKind.ERRORS, null, errors);
    }

    private static byte[] bytes(ReportKind kind, SnapshotDiff diff, List<ReportError> errors) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(kind, diff, errors, null, out);
        return out.toByteArray();
    }

    /**
     * Writes the full report of a snapshot (the layout of the added report: every entry) straight from its tables, as
     * a stream: with a stored snapshot, memory stays low however many entries there are. The stream is not closed.
     */
    public static void writeFull(SnapshotSource snapshot, EntityFilter filter, ColumnTags tags, OutputStream out) {
        writeFull(snapshot, filter, tags, List.of(), out);
    }

    /**
     * {@link #writeFull(SnapshotSource, EntityFilter, ColumnTags, OutputStream)}, with the sheets of the {@link
     * ReportContributions} in front.
     *
     * @param name the report's name
     */
    public static void writeFull(
            String name, SnapshotSource snapshot, EntityFilter filter, ColumnTags tags, OutputStream out) {
        writeFull(snapshot, filter, tags, ReportContributions.leadingSheetsOfFull(name, snapshot, filter), out);
    }

    private static void writeFull(
            SnapshotSource snapshot,
            EntityFilter filter,
            ColumnTags tags,
            List<ReportSheet> leading,
            OutputStream out) {
        write(out, workbook -> {
            Styles styles = new Styles(workbook);
            SheetNames names = new SheetNames();
            leading.forEach(sheet -> contributed(workbook, names, styles, sheet));
            Contents contents = new Contents(workbook, styles);
            for (TableSource table : snapshot.tables()) {
                if (!filter.includes(table.entity()) || table.size() == 0) {
                    continue;
                }
                String name = names.forEntity(table.entity());
                Sheet sheet = workbook.createSheet(name);
                int next = headers(sheet, table.entity(), table.columns(), tags, null, styles);
                try (RowCursor rows = table.cursor()) {
                    while (rows.hasNext()) {
                        textRow(sheet.createRow(next++), 0, rows.next().values(), null, null);
                    }
                }
                contents.add(List.of(name, table.entity(), Integer.toString(table.size())));
            }
        });
    }

    /** Whether the full report of the snapshot has entries (of the entities the filter includes). */
    public static boolean hasEntries(SnapshotSource snapshot, EntityFilter filter) {
        return snapshot.tables().stream().anyMatch(table -> filter.includes(table.entity()) && table.size() > 0);
    }

    /** A sheet a contribution adds: its tables one below the other, each with its title and a bold header row. */
    private static void contributed(SXSSFWorkbook workbook, SheetNames names, Styles styles, ReportSheet contributed) {
        Sheet sheet = workbook.createSheet(names.forEntity(contributed.name()));
        int next = 0;
        for (ReportTable table : contributed.tables()) {
            if (next > 0) {
                next++; // an empty row between tables
            }
            if (!table.title().isEmpty()) {
                headerCell(sheet.createRow(next++), 0, table.title(), styles.header);
            }
            headerRow(sheet.createRow(next++), 0, table.columns(), styles.header);
            for (List<String> row : table.rows()) {
                textRow(sheet.createRow(next++), 0, row, null, null);
            }
        }
    }

    private static void rows(
            SXSSFWorkbook workbook,
            SheetNames names,
            Styles styles,
            SnapshotDiff diff,
            ColumnTags tags,
            Function<EntityDiff, List<org.os890.deltabook.core.Row>> rowsOf) {
        Contents contents = new Contents(workbook, styles);
        for (EntityDiff entity : diff.entities()) {
            List<org.os890.deltabook.core.Row> rows = rowsOf.apply(entity);
            if (rows.isEmpty()) {
                continue;
            }
            String name = names.forEntity(entity.entity());
            Sheet sheet = workbook.createSheet(name);
            int next = headers(sheet, entity.entity(), entity.columns(), tags, null, styles);
            for (org.os890.deltabook.core.Row row : rows) {
                textRow(sheet.createRow(next++), 0, row.values(), null, null);
            }
            contents.add(List.of(name, entity.entity(), Integer.toString(rows.size())));
        }
    }

    private static void updated(
            SXSSFWorkbook workbook, SheetNames names, Styles styles, SnapshotDiff diff, ColumnTags tags) {
        Contents contents = new Contents(workbook, styles);
        for (EntityDiff entity : diff.entities()) {
            if (entity.updated().isEmpty()) {
                continue;
            }
            String name = names.forEntity(entity.entity());
            Sheet sheet = workbook.createSheet(name);
            int next = headers(sheet, entity.entity(), entity.columns(), tags, "row", styles);
            for (UpdatedRow row : entity.updated()) {
                Row old = sheet.createRow(next++);
                old.createCell(0).setCellValue("old");
                textRow(old, 1, row.oldValues(), row.changedColumns(), styles.changed);
                Row current = sheet.createRow(next++);
                current.createCell(0).setCellValue("new");
                textRow(current, 1, row.newValues(), row.changedColumns(), styles.changed);
            }
            contents.add(List.of(name, entity.entity(), Integer.toString(entity.updated().size())));
        }
    }

    private static void errors(SXSSFWorkbook workbook, SheetNames names, Styles styles, List<ReportError> errors) {
        Sheet sheet = workbook.createSheet(names.forEntity("errors"));
        Set<String> details = new LinkedHashSet<>();
        errors.forEach(error -> details.addAll(error.details().keySet()));
        List<String> columns = new ArrayList<>(List.of("entity", "key", "field", "message"));
        columns.addAll(details);
        headerRow(sheet.createRow(0), 0, columns, styles.header);
        sheet.createFreezePane(0, 1);
        int next = 1;
        for (ReportError error : errors) {
            List<String> values = new ArrayList<>();
            values.add(orEmpty(error.entity()));
            values.add(orEmpty(error.key()));
            values.add(orEmpty(error.field()));
            values.add(error.message());
            details.forEach(detail -> values.add(error.details().getOrDefault(detail, "")));
            textRow(sheet.createRow(next++), 0, values, null, null);
        }
    }

    /** The header row(s), optionally after a leading column; returns the next row. */
    private static int headers(
            Sheet sheet, String entity, List<Column> columns, ColumnTags tags, String leading, Styles styles) {
        int offset = leading == null ? 0 : 1;
        Row names = sheet.createRow(0);
        Row tagRow = tags == null ? null : sheet.createRow(1);
        if (leading != null) {
            headerCell(names, 0, leading, styles.header);
            if (tagRow != null) {
                headerCell(tagRow, 0, "", styles.header);
            }
        }
        for (int i = 0; i < columns.size(); i++) {
            Column column = columns.get(i);
            CellStyle style = column.key() ? styles.keyHeader : styles.header;
            headerCell(names, offset + i, column.name(), style);
            if (tagRow != null) {
                String tag = tags.tagOf(entity, column.name());
                headerCell(tagRow, offset + i, tag == null ? "" : tag, style);
            }
        }
        int rows = tagRow == null ? 1 : 2;
        sheet.createFreezePane(0, rows);
        return rows;
    }

    private static void headerRow(Row row, int offset, List<String> names, CellStyle style) {
        for (int i = 0; i < names.size(); i++) {
            headerCell(row, offset + i, names.get(i), style);
        }
    }

    private static void headerCell(Row row, int index, String value, CellStyle style) {
        var cell = row.createCell(index);
        cell.setCellValue(value);
        cell.setCellStyle(style);
    }

    private static void textRow(
            Row row, int offset, List<String> values, List<Integer> highlighted, CellStyle highlight) {
        for (int i = 0; i < values.size(); i++) {
            var cell = row.createCell(offset + i);
            cell.setCellValue(fitting(values.get(i)));
            if (highlight != null && highlighted != null && highlighted.contains(i)) {
                cell.setCellStyle(highlight);
            }
        }
    }

    /**
     * The text, cut to the {@value #MAX_CELL_TEXT} characters a cell holds (e.g. a long collection), ending with {@code
     * …}.
     */
    static String fitting(String text) {
        return text.length() <= MAX_CELL_TEXT ? text : text.substring(0, MAX_CELL_TEXT - 1) + "…";
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private static void write(OutputStream out, Consumer<SXSSFWorkbook> content) {
        // closing the streaming workbook also deletes its temporary files
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(WINDOW)) {
            content.accept(workbook);
            workbook.write(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Cell styles of one workbook. */
    private static final class Styles {
        final CellStyle header;
        final CellStyle keyHeader;
        final CellStyle changed;

        Styles(SXSSFWorkbook workbook) {
            Font bold = workbook.createFont();
            bold.setBold(true);
            header = workbook.createCellStyle();
            header.setFont(bold);
            keyHeader = workbook.createCellStyle();
            keyHeader.setFont(bold);
            keyHeader.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
            keyHeader.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            changed = workbook.createCellStyle();
            changed.setFillForegroundColor(IndexedColors.YELLOW.getIndex());
            changed.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        }
    }

    /** The first sheet of a diff report: every entity sheet with its full entity name and number of entries. */
    private static final class Contents {
        private final Sheet sheet;
        private int next = 1;

        Contents(SXSSFWorkbook workbook, Styles styles) {
            sheet = workbook.createSheet(SheetNames.CONTENTS);
            headerRow(sheet.createRow(0), 0, List.of("sheet", "entity", "entries"), styles.header);
            sheet.createFreezePane(0, 1);
        }

        void add(List<String> values) {
            textRow(sheet.createRow(next++), 0, values, null, null);
        }
    }
}
