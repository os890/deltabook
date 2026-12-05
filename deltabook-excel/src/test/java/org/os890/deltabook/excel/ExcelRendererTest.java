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

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.Snapshot;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.core.SnapshotTable;
import org.os890.deltabook.render.ReportContent;
import org.os890.deltabook.render.ReportRenderers;

class ExcelRendererTest {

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
    void foundByTheServiceLoaderAWorkbookPerReportAndNothingToReport() {
        assertThat(ReportRenderers.named("excel", List.of())).isInstanceOf(ExcelRenderer.class);
        assertThat(new ExcelRenderer().write(report, directory, "books"))
                .extracting(file -> file.getFileName().toString())
                .containsExactly("books-added.xlsx", "books-updated.xlsx", "books-removed.xlsx", "books-errors.xlsx");
        assertThat(new ExcelRenderer().write(empty, directory, "nothing")).isEmpty();
    }

    @Test
    void theFullReportIsStreamed() {
        assertThat(new ExcelRenderer().writeFull("inventory", after, EntityFilter.ALL, null, directory, "inventory"))
                .extracting(file -> file.getFileName().toString())
                .containsExactly("inventory-added.xlsx");
        assertThat(new ExcelRenderer().writeFull("x", Snapshot.EMPTY, EntityFilter.ALL, null, directory, "x"))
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
