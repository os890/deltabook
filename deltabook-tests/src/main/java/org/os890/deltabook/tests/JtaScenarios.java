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

import java.math.BigDecimal;
import java.util.List;
import jakarta.enterprise.inject.se.SeContainer;
import jakarta.enterprise.inject.se.SeContainerInitializer;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.os890.deltabook.cdi.ChangeReport;
import org.os890.deltabook.excel.ReportKind;
import org.os890.deltabook.tests.flow.BookData;
import org.os890.deltabook.tests.flow.ImportFailedException;
import org.os890.deltabook.tests.flow.ReportCollector;
import org.os890.deltabook.tests.jta.JtaBookImport;
import org.os890.deltabook.tests.jta.JtaPersistence;
import org.os890.deltabook.tests.model.Book;

/**
 * The JTA path (Geronimo transaction manager, JTA persistence unit): the reports follow the JTA transaction through the
 * {@code TransactionSynchronizationRegistry}, without any signal of the application.
 */
public abstract class JtaScenarios {

    private static final List<BookData> INITIAL = List.of(
            BookData.of(1, "one", "10.50", "A"), BookData.of(2, "two", "20", "A"), BookData.of(3, "three", "30", "B"));

    private SeContainer container;

    private ReportCollector collector;

    private JtaBookImport bookImport;

    @BeforeEach
    void boot() {
        container = SeContainerInitializer.newInstance().initialize();
        collector = container.select(ReportCollector.class).get();
        bookImport = container.select(JtaBookImport.class).get();
    }

    @AfterEach
    void shutdown() {
        container.close();
    }

    @Test
    void theReportFollowsTheJtaCommit() {
        int reportsBeforeTheCommit = bookImport.run(INITIAL, collector::count);

        assertThat(reportsBeforeTheCommit).isZero();
        assertThat(single())
                .hasName("jta-import")
                .isCommitted()
                .hasNoErrors()
                .hasKinds(ReportKind.ADDED)
                .diff()
                .hasCounts("Genre", 2, 0, 0)
                .hasCounts("Book", 3, 0, 0);
        assertThat(bookCount()).isEqualTo(3);
    }

    @Test
    void addedUpdatedAndRemovedInJta() {
        bookImport.run(INITIAL, collector::count);
        collector.clear();

        bookImport.run(
                List.of(
                        BookData.of(1, "one", "10.5", "A"),
                        BookData.of(2, "two", "25", "A"),
                        BookData.of(4, "four", "40", "B")),
                collector::count);

        assertThat(single())
                .isCommitted()
                .hasKinds(ReportKind.ADDED, ReportKind.UPDATED, ReportKind.REMOVED)
                .diff()
                .hasText("""
                        Book: 1 added, 1 updated, 1 removed
                          + 4: id=4, name=four, price=40, genre=B
                          ~ 2: price 20 -> 25
                          - 3: id=3, name=three, price=30, genre=B
                        """);
    }

    @Test
    void aJtaRollbackReportsOnlyTheErrors() {
        bookImport.run(INITIAL, collector::count);
        collector.clear();

        assertThatThrownBy(() -> bookImport.run(
                        List.of(BookData.of(1, "one", "11", "A"), BookData.of(2, "two", "-5", "A")), collector::count))
                .isInstanceOf(ImportFailedException.class);

        assertThat(single()).isRolledBack().hasKinds(ReportKind.ERRORS).hasErrors("the price must not be negative");
        assertThat(bookCount()).isEqualTo(3);
        assertThat(price(1)).isEqualByComparingTo("10.50");
    }

    @Test
    void aTransactionMarkedForRollbackTakesNoSnapshotAtClose() throws Exception {
        bookImport.runMarkedForRollback(INITIAL);

        ChangeReport report = single();
        assertThat(report).isRolledBack().hasKinds(ReportKind.ERRORS).hasErrors("given up");
        assertThat(report.isClosed()).isTrue();
        assertThat(report.diff()).isEmpty();
        assertThat(bookCount()).isZero();
    }

    @Test
    void aJtaCaptureNeedsATransaction() {
        assertThatThrownBy(bookImport::runWithoutTransaction)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("needs an active transaction");
        assertThat(collector.reports()).isEmpty();
    }

    private ChangeReport single() {
        assertThat(collector.reports()).hasSize(1);
        return collector.reports().getFirst();
    }

    private long bookCount() {
        try (EntityManager entityManager = jta().factory().createEntityManager()) {
            return entityManager.createQuery("select count(t) from Book t", Long.class).getSingleResult();
        }
    }

    private BigDecimal price(long id) {
        try (EntityManager entityManager = jta().factory().createEntityManager()) {
            return entityManager.find(Book.class, id).getPrice();
        }
    }

    private JtaPersistence jta() {
        return container.select(JtaPersistence.class).get();
    }
}
