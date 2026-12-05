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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.ColumnTags;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.Snapshot;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.core.SnapshotTable;

class ExcelReportsTest {

    private static final List<Column> COLUMNS =
            List.of(new Column("id", true), new Column("name", false), new Column("price", false));

    private static final String LONG_NAME = "A very long entity name: more than 31 characters";

    private final SnapshotDiff diff = SnapshotDiff.of(
            new Snapshot(List.of(
                    table("Book", row("1", "one", "10"), row("2", "two", "20"), row("3", "three", "30")),
                    table(LONG_NAME + " (1)", row("1", "x", "1")),
                    table(LONG_NAME + " (2)"))),
            new Snapshot(List.of(
                    table("Book", row("1", "one", "10"), row("2", "two", "25"), row("4", "four", "40")),
                    table(LONG_NAME + " (1)"),
                    table(LONG_NAME + " (2)", row("1", "y", "2")))));

    @Test
    void onlyTheReportsWithEntries() {
        assertThat(ExcelReports.render(diff, List.of(), null))
                .containsOnlyKeys(ReportKind.ADDED, ReportKind.UPDATED, ReportKind.REMOVED);
        assertThat(ExcelReports.render(null, List.of(ReportError.of("x")), null)).containsOnlyKeys(ReportKind.ERRORS);
        assertThat(ExcelReports.render(SnapshotDiff.of(Snapshot.EMPTY, Snapshot.EMPTY), List.of(), null))
                .isEmpty();
    }

    @Test
    void addedReportWithContentsAndSafeSheetNames() throws IOException {
        try (Workbook workbook = read(ExcelReports.render(diff, List.of(), null).get(ReportKind.ADDED))) {
            assertThat(cells(workbook.getSheet("contents")))
                    .containsExactly(
                            List.of("sheet", "entity", "entries"),
                            List.of("Book", "Book", "1"),
                            List.of("A very long entity name- more t", LONG_NAME + " (2)", "1"));
            assertThat(cells(workbook.getSheet("Book")))
                    .containsExactly(List.of("id", "name", "price"), List.of("4", "four", "40"));
            Sheet sheet = workbook.getSheet("Book");
            assertThat(sheet.getRow(0).getCell(0).getCellStyle().getFillForegroundColor())
                    .isEqualTo(IndexedColors.GREY_25_PERCENT.getIndex());
        }
    }

    @Test
    void removedReportAndUniqueSheetNames() throws IOException {
        try (Workbook workbook = read(ExcelReports.removed(diff))) {
            List<String> names = new ArrayList<>();
            workbook.forEach(sheet -> names.add(sheet.getSheetName()));
            assertThat(names).containsExactly("contents", "Book", "A very long entity name- more t");
            assertThat(cells(workbook.getSheet("Book")))
                    .containsExactly(List.of("id", "name", "price"), List.of("3", "three", "30"));
        }
    }

    @Test
    void updatedReportHighlightsTheChangedCells() throws IOException {
        try (Workbook workbook = read(ExcelReports.updated(diff))) {
            Sheet sheet = workbook.getSheet("Book");
            assertThat(cells(sheet))
                    .containsExactly(
                            List.of("row", "id", "name", "price"),
                            List.of("old", "2", "two", "20"),
                            List.of("new", "2", "two", "25"));
            assertThat(fill(sheet.getRow(2).getCell(3))).isEqualTo(IndexedColors.YELLOW.getIndex());
            assertThat(fill(sheet.getRow(2).getCell(2))).isNotEqualTo(IndexedColors.YELLOW.getIndex());
        }
    }

    @Test
    void columnTagsGiveASecondHeaderRow() throws IOException {
        ColumnTags tags = (entity, column) -> column.equals("price") ? entity + ":PRICE" : "";
        try (Workbook workbook = read(ExcelReports.render(diff, List.of(), tags).get(ReportKind.UPDATED))) {
            assertThat(cells(workbook.getSheet("Book")))
                    .startsWith(List.of("row", "id", "name", "price"), List.of("", "", "", "Book:PRICE"));
        }
    }

    @Test
    void errorsWithTheirDetailColumns() throws IOException {
        List<ReportError> errors = List.of(
                ReportError.of("price must be positive").on("Book", 4711L).at("price").with("line", 12),
                ReportError.of("unknown file").with("file", "a.xml").with("line", 3));
        try (Workbook workbook = read(ExcelReports.errors(errors))) {
            assertThat(cells(workbook.getSheet("errors")))
                    .containsExactly(
                            List.of("entity", "key", "field", "message", "line", "file"),
                            List.of("Book", "4711", "price", "price must be positive", "12", ""),
                            List.of("", "", "", "unknown file", "3", "a.xml"));
        }
    }

    @Test
    void theStreamedFullReportIsTheAddedReportOfTheFullDiff() throws IOException {
        Snapshot snapshot = new Snapshot(List.of(
                table("Book", row("2", "two", "20"), row("1", "one", "10")),
                table("Empty"),
                table("Genre", row("A", "a", "0"))));
        java.io.ByteArrayOutputStream streamed = new java.io.ByteArrayOutputStream();

        ExcelReports.writeFull(snapshot, EntityFilter.ALL, null, streamed);

        byte[] fromDiff = ExcelReports.added(SnapshotDiff.full(snapshot));
        try (Workbook expected = read(fromDiff);
                Workbook actual = read(streamed.toByteArray())) {
            List<String> sheets = new ArrayList<>();
            actual.forEach(sheet -> sheets.add(sheet.getSheetName()));
            assertThat(sheets).containsExactly("contents", "Book", "Genre");
            for (String sheet : sheets) {
                assertThat(cells(actual.getSheet(sheet))).isEqualTo(cells(expected.getSheet(sheet)));
            }
            assertThat(cells(actual.getSheet("Book")))
                    .containsExactly(
                            List.of("id", "name", "price"), List.of("1", "one", "10"), List.of("2", "two", "20"));
        }
        assertThat(ExcelReports.hasEntries(snapshot, EntityFilter.ALL)).isTrue();
        assertThat(ExcelReports.hasEntries(new Snapshot(List.of(table("Empty"))), EntityFilter.ALL)).isFalse();
    }

    @Test
    void aTextLongerThanACellHoldsIsCut() throws IOException {
        String longText = "x".repeat(40_000);
        Snapshot snapshot = new Snapshot(List.of(table("Book", row("1", longText, "1"))));

        try (Workbook workbook = read(ExcelReports.added(SnapshotDiff.full(snapshot)))) {
            String cell = workbook.getSheet("Book").getRow(1).getCell(1).getStringCellValue();
            assertThat(cell).hasSize(ExcelReports.MAX_CELL_TEXT).endsWith("x…");
        }
        assertThat(ExcelReports.fitting("short")).isEqualTo("short");
    }

    @Test
    void aDiffReportNeedsADiff() {
        assertThatThrownBy(() -> ExcelReports.write(
                        ReportKind.ADDED, null, List.of(), null, new java.io.ByteArrayOutputStream()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static short fill(Cell cell) {
        return cell.getCellStyle().getFillForegroundColor();
    }

    private static Workbook read(byte[] bytes) throws IOException {
        return new XSSFWorkbook(new ByteArrayInputStream(bytes));
    }

    private static List<List<String>> cells(Sheet sheet) {
        List<List<String>> rows = new ArrayList<>();
        sheet.forEach(row -> {
            List<String> values = new ArrayList<>();
            row.forEach(cell -> values.add(cell.getStringCellValue()));
            rows.add(values);
        });
        return rows;
    }

    private static Map.Entry<Key, List<String>> row(String... values) {
        return Map.entry(Key.of(values[0]), List.of(values));
    }

    @SafeVarargs
    private static SnapshotTable table(String entity, Map.Entry<Key, List<String>>... rows) {
        TreeMap<Key, List<String>> map = new TreeMap<>();
        for (Map.Entry<Key, List<String>> row : rows) {
            map.put(row.getKey(), row.getValue());
        }
        return new SnapshotTable(entity, COLUMNS, map);
    }
}
