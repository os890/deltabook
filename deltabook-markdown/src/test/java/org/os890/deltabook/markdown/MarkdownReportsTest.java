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

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.ColumnTags;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.Snapshot;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.core.SnapshotTable;
import org.os890.deltabook.render.ReportContent;
import org.os890.deltabook.render.ReportRenderers;

class MarkdownReportsTest {

    private static final List<Column> COLUMNS =
            List.of(new Column("id", true), new Column("name", false), new Column("price", false));

    private final Snapshot before = new Snapshot(List.of(table(row("1", "one", "10"), row("2", "two", "20"))));

    private final Snapshot after = new Snapshot(List.of(table(row("1", "one", "15"), row("3", "three", "30"))));

    private final SnapshotDiff diff = SnapshotDiff.of(before, after);

    private final ReportContent report = new ReportContent(
            "book-import",
            "COMMITTED",
            false,
            diff,
            List.of(ReportError.of("a | b").on("Book", 9L).at("price").with("line", 12)),
            null);

    private final ReportContent empty = new ReportContent("nothing", "ROLLED_BACK", false, null, List.of(), null);

    @TempDir
    Path directory;

    @Test
    void foundByTheServiceLoaderAndNothingToReport() {
        assertThat(ReportRenderers.named("markdown", List.of())).isInstanceOf(MarkdownRenderer.class);
        assertThat(ReportRenderers.named("summary", List.of())).isInstanceOf(SummaryRenderer.class);
        assertThat(new MarkdownRenderer().write(empty, directory, "nothing")).isEmpty();
        assertThat(new SummaryRenderer().write(empty, directory, "nothing")).isEmpty();
    }

    @Test
    void markdownHasAFilePerWorkbookAndATablePerSheet() {
        assertThat(new MarkdownRenderer().write(report, directory, "books"))
                .extracting(file -> file.getFileName().toString())
                .containsExactly("books-added.md", "books-updated.md", "books-removed.md", "books-errors.md");

        ColumnTags tags = (entity, column) -> column.equals("id") ? "" : column.toUpperCase(Locale.ROOT);
        Map<ReportKind, String> texts = MarkdownReports.render("book-import", diff, report.errors(), tags);
        assertThat(texts.get(ReportKind.ADDED))
                .isEqualTo("""
                        # book-import: added

                        ## contents

                        | sheet | entity | entries |
                        |---|---|---|
                        | Book | Book | 1 |

                        ## Book

                        | id | name | price |
                        |---|---|---|
                        |  | *NAME* | *PRICE* |
                        | 3 | three | 30 |
                        """);
        assertThat(texts.get(ReportKind.UPDATED))
                .endsWith("""
                        ## Book

                        | row | id | name | price |
                        |---|---|---|---|
                        |  |  | *NAME* | *PRICE* |
                        | old | 1 | one | **10** |
                        | new | 1 | one | **15** |
                        """);
        assertThat(texts.get(ReportKind.ERRORS))
                .isEqualTo("""
                        # book-import: errors

                        ## errors

                        | entity | key | field | message | line |
                        |---|---|---|---|---|
                        | Book | 9 | price | a \\| b | 12 |
                        """);
    }

    @Test
    void markdownCellsAreEscaped() {
        assertThat(MarkdownReports.cell("a|b *c* _d_ `e` <f> \\g\r\nh"))
                .isEqualTo("a\\|b \\*c\\* \\_d\\_ \\`e\\` \\<f> \\\\g<br>h");
    }

    @Test
    void summary() {
        assertThat(SummaryRenderer.text(report))
                .isEqualTo("""
                        # book-import

                        committed · 1 added, 1 updated, 1 removed · 1 error

                        ```text
                        Book: 1 added, 1 updated, 1 removed
                          + 3: id=3, name=three, price=30
                          ~ 1: price 10 -> 15
                          - 2: id=2, name=two, price=20
                        ```

                        ## Errors

                        | entity | key | field | message | details |
                        |---|---|---|---|---|
                        | Book | 9 | price | a \\| b | line=12 |
                        """);
        assertThat(new SummaryRenderer().write(report, directory, "books"))
                .extracting(file -> file.getFileName().toString())
                .containsExactly("books.md");
    }

    @Test
    void theStreamedFullReportIsTheAddedReportOfTheFullDiff() throws Exception {
        StringWriter streamed = new StringWriter();
        MarkdownReports.writeFull("inventory", after, EntityFilter.ALL, null, streamed);

        assertThat(streamed.toString())
                .isEqualTo(MarkdownReports.text(
                        ReportKind.ADDED, "inventory", SnapshotDiff.full(after), List.of(), null));
        assertThat(new MarkdownRenderer().writeFull("inventory", after, EntityFilter.ALL, null, directory, "inventory"))
                .extracting(file -> file.getFileName().toString())
                .containsExactly("inventory-added.md");
        assertThat(Files.readString(directory.resolve("inventory-added.md"))).isEqualTo(streamed.toString());
        assertThat(new MarkdownRenderer().writeFull("x", Snapshot.EMPTY, EntityFilter.ALL, null, directory, "x"))
                .isEmpty();
    }

    private static List<String> row(String... values) {
        return List.of(values);
    }

    @SafeVarargs
    private static SnapshotTable table(List<String>... rows) {
        Map<Key, List<String>> map = new TreeMap<>();
        for (List<String> row : rows) {
            map.put(Key.of(row.getFirst()), row);
        }
        return new SnapshotTable("Book", COLUMNS, new TreeMap<>(map));
    }
}
