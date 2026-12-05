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
package org.os890.deltabook.tests;

import static org.os890.deltabook.assertj.DeltabookAssertions.assertThat;
import static org.os890.deltabook.assertj.DeltabookAssertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.ArrayList;
import jakarta.enterprise.inject.se.SeContainer;
import jakarta.enterprise.inject.se.SeContainerInitializer;
import jakarta.persistence.EntityManager;

import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.os890.deltabook.cdi.ChangeReport;
import org.os890.deltabook.cdi.ChangeReporting;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.SnapshotFilter;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.core.store.JsonFileSnapshotStore;
import org.os890.deltabook.tests.flow.BookData;
import org.os890.deltabook.tests.flow.BookImport;
import org.os890.deltabook.tests.flow.ImportFailedException;
import org.os890.deltabook.tests.flow.ReportCollector;
import org.os890.deltabook.tests.infra.Database;
import org.os890.deltabook.tests.model.Book;
import org.os890.deltabook.tests.store.JdbcSnapshotStore;
import org.os890.deltabook.tests.store.RecordingSnapshotStore;
import org.os890.deltabook.tests.store.TestConfig;
import org.os890.deltabook.tests.store.TextRenderer;

/**
 * The snapshot stores, chosen by MicroProfile Config ({@code deltabook.snapshot.storage}): the built-in file store, a
 * custom store of the {@code ServiceLoader} (JDBC) and one that is a CDI bean. Each gives the same reports as memory
 * and releases its snapshots.
 */
public abstract class SnapshotStoreScenarios {

    private static final List<BookData> INITIAL = List.of(
            BookData.of(1, "one", "10.50", "A"), BookData.of(2, "two", "20", "A"), BookData.of(3, "three", "30", "B"));

    private static final List<BookData> CHANGED = List.of(
            BookData.of(1, "one", "10.5", "A"), BookData.of(2, "two", "25", "A"), BookData.of(4, "four", "40", "B"));

    private static final String CHANGES = """
            Book: 1 added, 1 updated, 1 removed
              + 4: id=4, name=four, price=40, genre=B
              ~ 2: price 20 -> 25
              - 3: id=3, name=three, price=30, genre=B
            """;

    @TempDir
    Path directory;

    private SeContainer container;

    private ReportCollector collector;

    private BookImport bookImport;

    @BeforeEach
    void boot() {
        container = SeContainerInitializer.newInstance().initialize();
        collector = container.select(ReportCollector.class).get();
        bookImport = container.select(BookImport.class).get();
    }

    @AfterEach
    void shutdown() {
        TestConfig.clear();
        container.close();
    }

    @Test
    void theFileStoreGivesTheSameReportsAndDeletesItsFiles() {
        TestConfig.set(StoreSettings.STORE, "file");
        TestConfig.set(JsonFileSnapshotStore.DIRECTORY, directory);
        TestConfig.set(JsonFileSnapshotStore.CHUNK_ROWS, 2);

        bookImport.run(INITIAL, collector::count);
        bookImport.run(CHANGED, collector::count);
        assertThatThrownBy(() -> bookImport.run(List.of(BookData.of(1, "one", "-1", "A")), collector::count))
                .isInstanceOf(ImportFailedException.class);

        assertThat(collector.reports().get(1)).isCommitted().diff().hasText(CHANGES);
        assertThat(collector.reports().get(2)).isRolledBack().hasKinds(ReportKind.ERRORS);
        assertThat(directory).isEmptyDirectory();
    }

    @Test
    void aStreamedFullReportWithTheFileStore(@TempDir Path out) throws Exception {
        TestConfig.set(StoreSettings.STORE, "file");
        TestConfig.set(JsonFileSnapshotStore.DIRECTORY, directory);
        TestConfig.set(JsonFileSnapshotStore.CHUNK_ROWS, 2);
        bookImport.run(INITIAL, collector::count);

        List<Path> files;
        try (EntityManager entityManager = container.select(Database.class).get().factory().createEntityManager()) {
            files = container.select(ChangeReporting.class).get()
                    .writeFullReport(entityManager, "inventory", out, SnapshotFilter.ALL, EntityFilter.of(Book.class));
        }

        assertThat(files)
                .extracting(file -> file.getFileName().toString())
                .containsExactly("inventory-added.xlsx", "inventory-overview.xlsx");
        try (Workbook workbook = new XSSFWorkbook(files.getFirst().toFile())) {
            List<String> sheets = new ArrayList<>();
            workbook.forEach(sheet -> sheets.add(sheet.getSheetName()));
            assertThat(sheets).containsExactly("summary", "contents", "Book");
            // two header rows (the BookColumnTags bean), three books
            assertThat(workbook.getSheet("Book").getLastRowNum()).isEqualTo(4);
        }
        assertThat(directory).isEmptyDirectory();
    }

    @Test
    void theReportFormatsOfTheConfigurationAndChosenOnes(@TempDir Path out) throws Exception {
        TestConfig.set(ChangeReport.FORMATS, "excel, json, markdown, summary");
        bookImport.run(INITIAL, collector::count);
        ChangeReport report = collector.reports().getFirst();

        assertThat(report.writeTo(out))
                .extracting(file -> file.getFileName().toString())
                .containsExactly("book-import-added.xlsx", "book-import-overview.xlsx", "book-import.json",
                        "book-import-added.md", "book-import-overview.md", "book-import.md");
        assertThat(java.nio.file.Files.readString(out.resolve("book-import-added.md")))
                .startsWith("# book-import: added\n\n## summary\n\n**report**\n\n")
                .contains("\n## contents\n\n| sheet | entity | entries |")
                .contains("\n## Book\n\n| id | name | price | genre |\n|---|---|---|---|\n| *BOOK\\_ID* |");
        assertThat(java.nio.file.Files.readString(out.resolve("book-import.md")))
                .startsWith("# book-import\n\ncommitted · 5 added, 0 updated, 0 removed · 0 errors");

        assertThat(report.writeTo(out, "books", EntityFilter.of(Book.class), "markdown", TextRenderer.NAME))
                .extracting(file -> file.getFileName().toString())
                .containsExactly("books-added.md", "books-overview.md", "books.txt");
        assertThat(java.nio.file.Files.readString(out.resolve("books.txt"))).startsWith("Book: 3 added");
        assertThatThrownBy(() -> report.writeTo(out, "x", EntityFilter.ALL, "pdf"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("no report format named 'pdf'");
    }

    @Test
    void aCustomStoreOfTheServiceLoader() {
        String url = "jdbc:h2:mem:store-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        TestConfig.set(StoreSettings.STORE, JdbcSnapshotStore.NAME);
        TestConfig.set(JdbcSnapshotStore.URL, url);

        bookImport.run(INITIAL, collector::count);
        bookImport.run(CHANGED, collector::count);

        assertThat(collector.reports().get(1)).isCommitted().diff().hasText(CHANGES);
        assertThat(JdbcSnapshotStore.rows(url)).isZero();
    }

    @Test
    void aCustomStoreThatIsACdiBean() {
        TestConfig.set(StoreSettings.STORE, RecordingSnapshotStore.NAME);
        RecordingSnapshotStore store = container.select(RecordingSnapshotStore.class).get();

        bookImport.run(INITIAL, collector::count);
        bookImport.run(CHANGED, collector::count);
        bookImport.runWithoutClosing(INITIAL);

        assertThat(collector.reports().get(1)).isCommitted().diff().hasText(CHANGES);
        // before and after of the two closed captures, before of the unclosed one: every one released
        assertThat(store.taken()).isEqualTo(5);
        assertThat(store.open()).isZero();
    }

    @Test
    void anUnknownStoreFailsTheCapture() {
        TestConfig.set(StoreSettings.STORE, "nowhere");

        assertThatThrownBy(() -> bookImport.run(INITIAL, collector::count))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("no snapshot store named 'nowhere' (deltabook.snapshot.storage); there are [");
        assertThat(collector.reports()).isEmpty();
    }
}
