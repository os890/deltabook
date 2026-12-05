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
package org.os890.deltabook.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.Snapshot;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.core.SnapshotTable;
import org.os890.deltabook.excel.ExcelRenderer;
import org.os890.deltabook.excel.ExcelReports;
import org.os890.deltabook.markdown.MarkdownRenderer;
import org.os890.deltabook.markdown.MarkdownReports;
import org.os890.deltabook.render.ExtraReport;
import org.os890.deltabook.render.ReportContent;
import org.os890.deltabook.render.ReportContributions;
import org.os890.deltabook.render.ReportSheet;
import org.os890.deltabook.render.ReportTable;

class ReportStatsTest {

    private static final String AT = "2026-12-05 10:00";

    private final ReportStats stats =
            new ReportStats(Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC));

    private final Snapshot before = new Snapshot(List.of(
            books(List.of("1", "one", "10"), List.of("2", "two", "20"), List.of("4", "four", "40"))));

    private final Snapshot after = new Snapshot(List.of(
            books(List.of("1", "one", "15"), List.of("3", "three", "30"), List.of("4", "FOUR", "41")),
            snapshotTable("Genre", List.of(new Column("code", true), new Column("name", false)),
                    List.of("A", "Genre A"))));

    private final List<ReportError> errors = List.of(
            ReportError.of("the price must not be negative").on("Book", 9L).at("price"),
            ReportError.of("the price must not be negative").on("Book", 10L).at("price"),
            ReportError.of("the name is missing").on("Book", 11L).at("name"));

    private final ReportContent report =
            new ReportContent("book-import", "COMMITTED", false, SnapshotDiff.of(before, after), errors, null);

    @TempDir
    Path directory;

    @Test
    void theSummaryOfTheUpdatedReport() {
        assertThat(stats.leadingSheets(ReportKind.UPDATED, report)).containsExactly(new ReportSheet("summary", List.of(
                table("report", List.of("report", "kind", "outcome", "written at", "sheets", "entries"),
                        List.of("book-import", "updated", "committed", AT, "1", "2")),
                table("entities",
                        List.of("entity", "entries", "share", "changed cells", "most changed columns"),
                        List.of("Book", "2", "100 %", "3", "price (2), name (1)"),
                        List.of("total", "2", "100 %", "3", "")))));
    }

    @Test
    void theSummaryOfTheAddedReport() {
        assertThat(stats.leadingSheets(ReportKind.ADDED, report).getFirst().tables().get(1)).isEqualTo(
                table("entities", List.of("entity", "entries", "share"),
                        List.of("Book", "1", "50 %"), List.of("Genre", "1", "50 %"), List.of("total", "2", "100 %")));
    }

    @Test
    void theSummaryOfTheErrorsReport() {
        assertThat(stats.leadingSheets(ReportKind.ERRORS, report).getFirst().tables()).containsExactly(
                table("report", List.of("report", "kind", "outcome", "written at", "sheets", "entries"),
                        List.of("book-import", "errors", "committed", AT, "1", "3")),
                table("errors per entity", List.of("entity", "errors"), List.of("Book", "3")),
                table("errors per field", List.of("entity", "field", "errors"),
                        List.of("Book", "price", "2"), List.of("Book", "name", "1")),
                table("errors per message", List.of("message", "errors"),
                        List.of("the price must not be negative", "2"), List.of("the name is missing", "1")));
    }

    @Test
    void theOverviewOfAllReports() {
        assertThat(stats.reports(report)).containsExactly(new ExtraReport("overview", List.of(
                new ReportSheet("overview", List.of(
                        table("report", List.of("report", "outcome", "written at", "entities", "changes", "errors"),
                                List.of("book-import", "committed", AT, "2", "5", "3")),
                        table("entities", List.of("entity", "entries before", "entries after", "added", "updated",
                                        "removed", "changes"),
                                List.of("Book", "3", "3", "1", "2", "1", "4"),
                                List.of("Genre", "0", "1", "1", "0", "0", "1"),
                                List.of("total", "3", "4", "2", "2", "1", "5")),
                        table("reports", List.of("report", "entries"),
                                List.of("added", "2"), List.of("updated", "2"), List.of("removed", "1"),
                                List.of("errors", "3")))))));
        ReportContent nothing = new ReportContent("x", "ROLLED_BACK", false, null, List.of(), null);
        assertThat(stats.reports(nothing)).isEmpty();
    }

    @Test
    void theFormatsRenderTheStatisticsInAddition() throws IOException {
        assertThat(ReportContributions.available()).hasExactlyElementsOfTypes(ReportStats.class);

        List<Path> workbooks = new ExcelRenderer().write(report, directory, "books");
        assertThat(workbooks).extracting(file -> file.getFileName().toString()).containsExactly(
                "books-added.xlsx", "books-updated.xlsx", "books-removed.xlsx", "books-errors.xlsx",
                "books-overview.xlsx");
        assertThat(sheets(ExcelReports.render(report).get(ReportKind.UPDATED)))
                .containsExactly("summary", "contents", "Book");
        assertThat(sheets(ExcelReports.render(report).get(ReportKind.ERRORS))).containsExactly("summary", "errors");
        assertThat(sheets(Files.readAllBytes(workbooks.getLast()))).containsExactly("overview");

        String markdown = MarkdownReports.render(report).get(ReportKind.UPDATED);
        assertThat(markdown.indexOf("\n## summary\n")).isPositive().isLessThan(markdown.indexOf("\n## contents\n"));
        assertThat(markdown).contains("**entities**\n\n"
                + "| entity | entries | share | changed cells | most changed columns |\n|---|---|---|---|---|\n"
                + "| Book | 2 | 100 % | 3 | price (2), name (1) |");
        assertThat(new MarkdownRenderer().write(report, directory, "books"))
                .extracting(file -> file.getFileName().toString()).last().isEqualTo("books-overview.md");
        assertThat(Files.readString(directory.resolve("books-overview.md")))
                .startsWith("# book-import: overview\n\n## overview\n\n**report**\n\n");
    }

    @Test
    void streamedFullReportsGetTheStatisticsToo() throws IOException {
        assertThat(new ExcelRenderer().writeFull("inventory", after, EntityFilter.ALL, null, directory, "inventory"))
                .extracting(file -> file.getFileName().toString())
                .containsExactly("inventory-added.xlsx", "inventory-overview.xlsx");
        assertThat(sheets(Files.readAllBytes(directory.resolve("inventory-added.xlsx"))))
                .containsExactly("summary", "contents", "Book", "Genre");

        StringWriter markdown = new StringWriter();
        MarkdownReports.writeFull("inventory", after, EntityFilter.ALL, null, markdown);
        assertThat(markdown.toString()).contains("\n## summary\n").contains("| Genre | 1 | 25 % |");
        assertThat(stats.reportsOfFull("inventory", after, EntityFilter.ALL).getFirst().sheets().getFirst().tables()
                .get(1).rows()).containsExactly(
                        List.of("Book", "0", "3", "3", "0", "0", "3"),
                        List.of("Genre", "0", "1", "1", "0", "0", "1"),
                        List.of("total", "0", "4", "4", "0", "0", "4"));
        assertThat(stats.reportsOfFull("x", Snapshot.EMPTY, EntityFilter.ALL)).isEmpty();
    }

    @Test
    void shares() {
        assertThat(ReportStats.share(1, 3)).isEqualTo("33 %");
        assertThat(ReportStats.share(2, 3)).isEqualTo("67 %");
        assertThat(ReportStats.share(0, 0)).isEqualTo("0 %");
    }

    @SafeVarargs
    private static ReportTable table(String title, List<String> columns, List<String>... rows) {
        return new ReportTable(title, columns, List.of(rows));
    }

    @SafeVarargs
    private static SnapshotTable books(List<String>... rows) {
        List<Column> columns = List.of(new Column("id", true), new Column("name", false), new Column("price", false));
        return snapshotTable("Book", columns, rows);
    }

    @SafeVarargs
    private static SnapshotTable snapshotTable(String entity, List<Column> columns, List<String>... rows) {
        Map<Key, List<String>> map = new TreeMap<>();
        for (List<String> row : rows) {
            map.put(Key.of(row.getFirst()), row);
        }
        return new SnapshotTable(entity, columns, new TreeMap<>(map));
    }

    private static List<String> sheets(byte[] workbook) throws IOException {
        try (Workbook read = WorkbookFactory.create(new ByteArrayInputStream(workbook))) {
            List<String> names = new ArrayList<>();
            read.forEach(sheet -> names.add(sheet.getSheetName()));
            return names;
        }
    }
}
