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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import jakarta.enterprise.inject.se.SeContainer;
import jakarta.enterprise.inject.se.SeContainerInitializer;
import jakarta.persistence.EntityManager;

import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.os890.deltabook.cdi.ChangeCapture;
import org.os890.deltabook.cdi.ChangeReport;
import org.os890.deltabook.cdi.ChangeReporting;
import org.os890.deltabook.cdi.DeltabookExtension;
import org.os890.deltabook.core.EntityDiff;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.core.SnapshotFilter;
import org.os890.deltabook.excel.ExcelReports;
import org.os890.deltabook.tests.broken.BrokenPersistence;
import org.os890.deltabook.tests.broken.Shouting;
import org.os890.deltabook.tests.flow.BookData;
import org.os890.deltabook.tests.flow.BookImport;
import org.os890.deltabook.tests.flow.ImportFailedException;
import org.os890.deltabook.tests.flow.ReportCollector;
import org.os890.deltabook.tests.infra.Database;
import org.os890.deltabook.tests.model.Book;
import org.os890.deltabook.tests.model.Genre;

/**
 * The scenarios of the CDI integration, run by every CDI container module (one container per test, booted by {@link
 * SeContainerInitializer}, i.e. by whichever implementation is on the class path).
 */
public abstract class ChangeReportingScenarios {

    private static final List<BookData> INITIAL = List.of(
            BookData.of(1, "one", "10.50", "A"), BookData.of(2, "two", "20", "A"), BookData.of(3, "three", "30", "B"));

    private SeContainer container;

    private ReportCollector collector;

    private BookImport bookImport;

    /** A part of the name of the container's {@code BeanManager} class ({@code weld}, {@code webbeans}). */
    protected abstract String expectedContainer();

    @BeforeEach
    void boot() {
        container = SeContainerInitializer.newInstance().initialize();
        collector = bean(ReportCollector.class);
        bookImport = bean(BookImport.class);
    }

    @AfterEach
    void shutdown() {
        if (container.isRunning()) {
            container.close();
        }
    }

    @Test
    void runsOnTheExpectedContainer() {
        assertThat(container.getBeanManager().getClass().getName()).containsIgnoringCase(expectedContainer());
    }

    @Test
    void theFirstImportReportsAddedEntriesAfterTheCommit() throws IOException {
        int reportsBeforeTheCommit = bookImport.run(INITIAL, collector::count);

        assertThat(reportsBeforeTheCommit).isZero();
        ChangeReport report = single();
        assertThat(report.name()).isEqualTo("book-import");
        assertThat(report.outcome()).isEqualTo(ChangeReport.Outcome.COMMITTED);
        assertThat(report.kinds()).containsExactly(ReportKind.ADDED);
        assertThat(report.diff().orElseThrow().counts())
                .containsExactly(new SnapshotDiff.Counts("Genre", 2, 0, 0), new SnapshotDiff.Counts("Book", 3, 0, 0));
        try (Workbook workbook = read(ExcelReports.render(report.content()).get(ReportKind.ADDED))) {
            assertThat(cells(workbook.getSheet("contents")))
                    .containsExactly(
                            List.of("sheet", "entity", "entries"),
                            List.of("Genre", "Genre", "2"),
                            List.of("Book", "Book", "3"));
            assertThat(cells(workbook.getSheet("Book")))
                    .containsExactly(
                            List.of("id", "name", "price", "genre"),
                            List.of("BOOK_ID", "BOOK_NAME", "BOOK_PRICE", "BOOK_GENRE"),
                            List.of("1", "one", "10.5", "A"),
                            List.of("2", "two", "20", "A"),
                            List.of("3", "three", "30", "B"));
        }
    }

    @Test
    void theSecondImportReportsAddedUpdatedAndRemovedEntries(@TempDir Path directory) throws IOException {
        bookImport.run(INITIAL, collector::count);
        collector.clear();

        bookImport.run(
                List.of(
                        BookData.of(1, "one", "10.5", "A"),
                        BookData.of(2, "two", "25", "A"),
                        BookData.of(4, "four", "40", "B")),
                collector::count);

        ChangeReport report = single();
        assertThat(report.kinds()).containsExactly(ReportKind.ADDED, ReportKind.UPDATED, ReportKind.REMOVED);
        EntityDiff books = report.diff().orElseThrow().entity("Book").orElseThrow();
        assertThat(books.added()).extracting(row -> row.key()).containsExactly(Key.of("4"));
        assertThat(books.removed()).extracting(row -> row.key()).containsExactly(Key.of("3"));
        assertThat(books.updated()).singleElement().satisfies(row -> {
            assertThat(row.key()).isEqualTo(Key.of("2"));
            assertThat(row.changedColumns()).containsExactly(2);
        });
        assertThat(report.diff().orElseThrow().entity("Genre").orElseThrow().isEmpty()).isTrue();
        try (Workbook workbook = read(ExcelReports.render(report.content()).get(ReportKind.UPDATED))) {
            Sheet sheet = workbook.getSheet("Book");
            assertThat(cells(sheet))
                    .containsExactly(
                            List.of("row", "id", "name", "price", "genre"),
                            List.of("", "BOOK_ID", "BOOK_NAME", "BOOK_PRICE", "BOOK_GENRE"),
                            List.of("old", "2", "two", "20", "A"),
                            List.of("new", "2", "two", "25", "A"));
            assertThat(sheet.getRow(3).getCell(3).getCellStyle().getFillForegroundColor())
                    .isEqualTo(IndexedColors.YELLOW.getIndex());
        }

        List<Path> files = report.writeTo(directory);

        assertThat(files)
                .extracting(file -> file.getFileName().toString())
                .containsExactly("book-import-added.xlsx", "book-import-updated.xlsx", "book-import-removed.xlsx",
                        "book-import-overview.xlsx"); // the overview of deltabook-report-stats
        assertThat(files).allSatisfy(file -> assertThat(Files.size(file)).isPositive());
    }

    @Test
    void theReportsOfAFlowInAssertions() {
        bookImport.run(INITIAL, collector::count);
        collector.clear();

        bookImport.run(
                List.of(
                        BookData.of(1, "one", "10.5", "A"),
                        BookData.of(2, "two", "25", "A"),
                        BookData.of(4, "four", "40", "B")),
                collector::count);
        assertThatThrownBy(() -> bookImport.run(List.of(BookData.of(1, "one", "-1", "A")), collector::count))
                .isInstanceOf(ImportFailedException.class);

        assertThat(collector.reports().get(0))
                .hasName("book-import")
                .isCommitted()
                .hasNoErrors()
                .hasKinds(ReportKind.ADDED, ReportKind.UPDATED, ReportKind.REMOVED)
                .diff()
                .hasText("""
                        Book: 1 added, 1 updated, 1 removed
                          + 4: id=4, name=four, price=40, genre=B
                          ~ 2: price 20 -> 25
                          - 3: id=3, name=three, price=30, genre=B
                        """)
                .entity("Book")
                .updated("2")
                .hasChangedColumns("price");
        assertThat(collector.reports().get(1))
                .isRolledBack()
                .hasKinds(ReportKind.ERRORS)
                .hasErrors("the price must not be negative");
    }

    @Test
    void oneCaptureGivesSeveralReportsByEntity(@TempDir Path directory) throws IOException {
        EntityFilter genres = EntityFilter.of(Genre.class);
        EntityFilter books = EntityFilter.of(Book.class);

        bookImport.run(INITIAL, collector::count);
        ChangeReport first = single();
        assertThat(first.kinds(genres)).containsExactly(ReportKind.ADDED);
        assertThat(first).diff(genres).hasCounts("Genre", 2, 0, 0);
        try (Workbook workbook = read(ExcelReports.render(first.content(genres)).get(ReportKind.ADDED))) {
            List<String> sheets = new ArrayList<>();
            workbook.forEach(sheet -> sheets.add(sheet.getSheetName()));
            assertThat(sheets).containsExactly("summary", "contents", "Genre"); // summary: deltabook-report-stats
        }
        collector.clear();

        bookImport.run(
                List.of(
                        BookData.of(1, "one", "10.5", "A"),
                        BookData.of(2, "two", "25", "A"),
                        BookData.of(4, "four", "40", "B")),
                collector::count);
        ChangeReport second = single();

        assertThat(second.kinds(genres)).isEmpty();
        assertThat(second).diff(books).hasText("""
                Book: 1 added, 1 updated, 1 removed
                  + 4: id=4, name=four, price=40, genre=B
                  ~ 2: price 20 -> 25
                  - 3: id=3, name=three, price=30, genre=B
                """);
        assertThat(second.writeTo(directory, "books", books))
                .extracting(file -> file.getFileName().toString())
                .containsExactly("books-added.xlsx", "books-updated.xlsx", "books-removed.xlsx", "books-overview.xlsx");
        assertThat(second.writeTo(directory, "genres", genres)).isEmpty();
    }

    @Test
    void aFullReportListsEverythingAsAdded(@TempDir Path directory) {
        bookImport.run(INITIAL, collector::count);
        collector.clear();

        ChangeReport full = bookImport.fullReport("inventory");

        assertThat(full)
                .isFull()
                .isCommitted()
                .hasNoErrors()
                .hasKinds(ReportKind.ADDED)
                .diff()
                .hasCounts("Genre", 2, 0, 0)
                .hasCounts("Book", 3, 0, 0);
        assertThat(full.writeTo(directory))
                .extracting(file -> file.getFileName().toString())
                .containsExactly("inventory-added.xlsx", "inventory-overview.xlsx");
        // returned, not fired: observers of changes do not get it
        assertThat(collector.reports()).isEmpty();

        assertThat(bookImport.fullReportWithNewGenre("Z")).isFull().diff().hasCounts("Genre", 3, 0, 0);
        try (EntityManager entityManager = bean(Database.class).factory().createEntityManager()) {
            ChangeReport books = bean(ChangeReporting.class)
                    .fullReport(entityManager, "books", SnapshotFilter.tables(EntityFilter.of(Book.class)));
            assertThat(books).diff().hasCounts("Book", 3, 0, 0);
            assertThat(books.diff().orElseThrow().entities()).hasSize(1);
        }
    }

    @Test
    void aSavedSnapshotComparesWithTheDatabaseLaterAndWithAnotherSavedOne(@TempDir Path directory) {
        ChangeReporting reporting = bean(ChangeReporting.class);
        Path december = directory.resolve("december.deltabook");
        Path january = directory.resolve("january.deltabook");
        bookImport.run(INITIAL, collector::count);
        try (EntityManager entityManager = bean(Database.class).factory().createEntityManager()) {
            reporting.saveSnapshot(entityManager, december, SnapshotFilter.ALL);
        }
        bookImport.run(
                List.of(
                        BookData.of(1, "one", "10.5", "A"),
                        BookData.of(2, "two", "25", "A"),
                        BookData.of(4, "four", "40", "B")),
                collector::count);
        String changes = """
                Book: 1 added, 1 updated, 1 removed
                  + 4: id=4, name=four, price=40, genre=B
                  ~ 2: price 20 -> 25
                  - 3: id=3, name=three, price=30, genre=B
                """;

        try (EntityManager entityManager = bean(Database.class).factory().createEntityManager()) {
            ChangeReport since = reporting.compare(entityManager, "since-december", december, SnapshotFilter.ALL);
            assertThat(since).hasName("since-december").isCommitted().hasNoErrors().diff().hasText(changes);

            ChangeReport books = reporting.compare(
                    entityManager, "books", december, SnapshotFilter.tables(EntityFilter.of(Book.class)));
            assertThat(books.diff().orElseThrow().entities()).extracting(EntityDiff::entity).containsExactly("Book");

            reporting.saveSnapshot(entityManager, january, SnapshotFilter.ALL);
        }
        assertThat(reporting.compare("december-to-january", december, january)).diff().hasText(changes);
        // returned, not fired: only the two imports were observed
        assertThat(collector.reports()).hasSize(2);
    }

    @Test
    void aRollbackReportsOnlyTheErrors() throws IOException {
        bookImport.run(INITIAL, collector::count);
        collector.clear();

        assertThatThrownBy(() -> bookImport.run(
                        List.of(BookData.of(1, "one", "11", "A"), BookData.of(2, "two", "-5", "A")), collector::count))
                .isInstanceOf(ImportFailedException.class);

        ChangeReport report = single();
        assertThat(report.outcome()).isEqualTo(ChangeReport.Outcome.ROLLED_BACK);
        assertThat(report.diff()).isEmpty();
        assertThat(report.kinds()).containsExactly(ReportKind.ERRORS);
        assertThat(report.errors())
                .containsExactly(ReportError.of("the price must not be negative")
                        .on("Book", 2L)
                        .at("price")
                        .with("delivered", "-5"));
        try (Workbook workbook = read(ExcelReports.render(report.content()).get(ReportKind.ERRORS))) {
            assertThat(cells(workbook.getSheet("errors")))
                    .containsExactly(
                            List.of("entity", "key", "field", "message", "delivered"),
                            List.of("Book", "2", "price", "the price must not be negative", "-5"));
        }
        assertThat(bookCount()).isEqualTo(3);
    }

    @Test
    void errorsOfACommittedFlowAreReportedWithTheDiff() {
        bookImport.runLenient(List.of(BookData.of(1, "one", "1", "A"), BookData.of(2, "two", "-1", "A")));

        ChangeReport report = single();
        assertThat(report.isCommitted()).isTrue();
        assertThat(report.kinds()).containsExactly(ReportKind.ADDED, ReportKind.ERRORS);
        assertThat(ExcelReports.render(report.content())).containsOnlyKeys(ReportKind.ADDED, ReportKind.ERRORS);
    }

    @Test
    void aFilteredCaptureReportsOnlyTheFilteredEntries() {
        bookImport.run(INITIAL, collector::count);
        collector.clear();

        bookImport.runForGenre("A", List.of(BookData.of(1, "one", "12", "A"), BookData.of(5, "five", "50", "A")));

        ChangeReport report = single();
        assertThat(report.name()).isEqualTo("import-A");
        EntityDiff books = report.diff().orElseThrow().entity("Book").orElseThrow();
        assertThat(books.added()).extracting(row -> row.key()).containsExactly(Key.of("5"));
        assertThat(books.updated()).extracting(row -> row.key()).containsExactly(Key.of("1"));
        assertThat(books.removed()).extracting(row -> row.key()).containsExactly(Key.of("2"));
        assertThat(bookCount()).isEqualTo(3);
    }

    @Test
    void aQueryRestrictedCaptureReportsOnlyTheMatchingEntries() {
        bookImport.run(INITIAL, collector::count);
        collector.clear();

        bookImport.runForGenreByQuery(
                "A", List.of(BookData.of(1, "one", "12", "A"), BookData.of(5, "five", "50", "A")));

        ChangeReport report = single();
        assertThat(report.name()).isEqualTo("query-import-A");
        EntityDiff books = report.diff().orElseThrow().entity("Book").orElseThrow();
        assertThat(books.added()).extracting(row -> row.key()).containsExactly(Key.of("5"));
        assertThat(books.updated()).extracting(row -> row.key()).containsExactly(Key.of("1"));
        assertThat(books.removed()).extracting(row -> row.key()).containsExactly(Key.of("2"));
    }

    @Test
    void notReportedChangesGiveNoDiff() {
        bookImport.run(INITIAL, collector::count);
        collector.clear();

        assertThat(bookImport.touchOnly()).isTrue();

        assertThat(single().isEmpty()).isTrue();
    }

    @Test
    @SuppressWarnings("try") // the captures are only opened and closed
    void anEntityManagerAndATransactionOfTheApplicationsOwn() {
        ChangeReporting reporting = bean(ChangeReporting.class);
        try (EntityManager entityManager = bean(Database.class).factory().createEntityManager()) {
            entityManager.getTransaction().begin();
            try (ChangeCapture capture = reporting.capture(entityManager, "manual")) {
                entityManager.persist(new Genre("M", "manual"));
            }
            assertThat(collector.reports()).isEmpty();
            reporting.commit(entityManager);

            entityManager.getTransaction().begin();
            try (ChangeCapture capture = reporting.capture(entityManager, "rolled back")) {
                entityManager.persist(new Genre("R", "rolled back"));
            }
            reporting.rollback(entityManager);
        }

        assertThat(collector.reports()).hasSize(2);
        ChangeReport manual = collector.reports().get(0);
        assertThat(manual.name()).isEqualTo("manual");
        assertThat(manual.diff().orElseThrow().entity("Genre").orElseThrow().added())
                .extracting(row -> row.key())
                .containsExactly(Key.of("M"));
        ChangeReport rolledBack = collector.reports().get(1);
        assertThat(rolledBack.outcome()).isEqualTo(ChangeReport.Outcome.ROLLED_BACK);
        assertThat(rolledBack.isEmpty()).isTrue();
    }

    @Test
    @SuppressWarnings("try") // the capture is only opened and closed
    void aResourceLocalTransactionReportsOnTheApplicationsSignal() {
        ChangeReporting reporting = bean(ChangeReporting.class);
        try (EntityManager entityManager = bean(Database.class).factory().createEntityManager()) {
            entityManager.getTransaction().begin();
            try (ChangeCapture capture = reporting.capture(entityManager, "signal")) {
                entityManager.persist(new Genre("S", "signal"));
            }
            entityManager.getTransaction().commit();
            assertThat(collector.reports()).isEmpty();

            assertThat(reporting.completed(entityManager, true)).isEqualTo(1);
            assertThat(reporting.completed(entityManager, true)).isZero();
        }
        assertThat(single().name()).isEqualTo("signal");
        assertThat(single().isCommitted()).isTrue();
    }

    @Test
    void aCaptureNeedsATransaction() {
        ChangeReporting reporting = bean(ChangeReporting.class);
        try (EntityManager entityManager = bean(Database.class).factory().createEntityManager()) {
            assertThatThrownBy(() -> reporting.capture(entityManager, "no transaction"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("needs an active transaction");
        }
    }

    @Test
    void aFailingObserverDoesNotUndoTheCommit() {
        collector.failing(true);

        bookImport.run(INITIAL, collector::count);

        assertThat(collector.reports()).hasSize(1);
        assertThat(bookCount()).isEqualTo(3);
    }

    @Test
    void anUnclosedCaptureReportsTheErrorsButNoDiff() {
        bookImport.runWithoutClosing(INITIAL);

        ChangeReport report = single();
        assertThat(report.isCommitted()).isTrue();
        assertThat(report.isClosed()).isFalse();
        assertThat(report.diff()).isEmpty();
        assertThat(report.kinds()).containsExactly(ReportKind.ERRORS);
    }

    @Test
    void unsupportedEntitiesFailTheStartup() {
        List<String> logged = new java.util.concurrent.CopyOnWriteArrayList<>();
        java.util.logging.Logger log = java.util.logging.Logger.getLogger(DeltabookExtension.class.getName());
        java.util.logging.Handler handler = new java.util.logging.Handler() {
            @Override
            public void publish(java.util.logging.LogRecord record) {
                logged.add(record.getMessage());
            }

            @Override
            public void flush() {}

            @Override
            public void close() {}
        };
        log.addHandler(handler);
        try {
            assertThatThrownBy(() -> ownContainer().addBeanClasses(BrokenPersistence.class).initialize().close())
                    .isInstanceOf(jakarta.enterprise.inject.spi.DeploymentException.class);
        } finally {
            log.removeHandler(handler);
        }
        assertThat(logged)
                .anySatisfy(message -> assertThat(message)
                        .contains("BrokenBook.code: the converter " + Shouting.class.getName()
                                + " accepts java.lang.String, not java.lang.Long"));
    }

    @Test
    void theStartupCheckCanBeTurnedOff() {
        System.setProperty(DeltabookExtension.VALIDATE, "false");
        try (SeContainer started = ownContainer().addBeanClasses(BrokenPersistence.class).initialize()) {
            assertThat(started.isRunning()).isTrue();
        } finally {
            System.clearProperty(DeltabookExtension.VALIDATE);
        }
    }

    @Test
    void theStartupCheckKeepsTheModelForTheCaptures() {
        try (EntityManager entityManager = bean(Database.class).factory().createEntityManager()) {
            ChangeReporting reporting = bean(ChangeReporting.class);
            assertThat(reporting.model(entityManager)).isSameAs(reporting.model(bean(Database.class).factory()));
            assertThat(reporting.model(entityManager).tables())
                    .extracting(table -> table.name())
                    .containsExactly("Genre", "Book");
        }
    }

    /**
     * A second container next to the test's, on a class loader of its own: OpenWebBeans SE runs one container per class
     * loader, and a failed startup keeps its class loader registered.
     */
    private static SeContainerInitializer ownContainer() {
        return SeContainerInitializer.newInstance()
                .setClassLoader(new java.net.URLClassLoader(
                        new java.net.URL[0], ChangeReportingScenarios.class.getClassLoader()));
    }

    protected <T> T bean(Class<T> type) {
        return container.select(type).get();
    }

    private ChangeReport single() {
        assertThat(collector.reports()).hasSize(1);
        return collector.reports().getFirst();
    }

    private long bookCount() {
        try (EntityManager entityManager = bean(Database.class).factory().createEntityManager()) {
            return entityManager
                    .createQuery("select count(t) from Book t", Long.class)
                    .getSingleResult();
        }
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

}
