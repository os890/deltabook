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
package org.os890.deltabook.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.os890.deltabook.core.model.Assignment;
import org.os890.deltabook.core.model.Book;
import org.os890.deltabook.core.model.Bundle;
import org.os890.deltabook.core.model.Genre;
import org.os890.deltabook.core.model.Holiday;
import org.os890.deltabook.core.model.Note;
import org.os890.deltabook.core.model.Offer;
import org.os890.deltabook.core.model.Product;
import org.os890.deltabook.core.model.Rate;
import org.os890.deltabook.core.model.Service;
import org.os890.deltabook.core.model.Validity;

class SnapshotsTest {

    private EntityManagerFactory factory;

    private SnapshotModel model;

    @BeforeEach
    void start() {
        factory = Jpa.create("model");
        model = SnapshotModel.of(factory.getMetamodel());
        Jpa.inTransaction(factory, entityManager -> {
            Genre a = new Genre("A", "Genre A");
            Genre b = new Genre("B", "Genre B");
            entityManager.persist(a);
            entityManager.persist(b);
            Book t10 = new Book(10L, "ten", new BigDecimal("10.50"), new Validity(LocalDate.of(2026, 1, 1), null), a);
            Book t9 = new Book(9L, "nine", new BigDecimal("9.000"), null, b);
            entityManager.persist(t10);
            entityManager.persist(t9);
            entityManager.persist(new Assignment(t10, b, 3));
            entityManager.persist(new Rate("EUR", LocalDate.of(2026, 1, 2), new BigDecimal("1.0800")));
            Holiday holiday = new Holiday(LocalDate.of(2026, 12, 25), "Christmas");
            holiday.setRemark("not reported");
            entityManager.persist(holiday);
            entityManager.persist(new Product(1L, "plain"));
            entityManager.persist(new Service(2L, "service", "9-17"));
            entityManager.persist(new Bundle(3L, "bundle", 4));
            entityManager.persist(new Note("not reported"));
            entityManager.persist(new Offer(
                    1L, "  cheap ", new BigDecimal("9.5"), a, new Validity(LocalDate.of(2026, 1, 1), null)));
            entityManager.persist(new Offer(2L, null, null, null, null));
        });
    }

    @AfterEach
    void stop() {
        factory.close();
    }

    @Test
    void everyReportedEntryInKeyOrderAsCanonicalText() {
        Snapshot snapshot = inTransaction(entityManager -> Snapshots.take(entityManager, model));

        assertThat(snapshot.lines())
                .containsExactly(
                        "Genre|A|A|Genre A",
                        "Genre|B|B|Genre B",
                        "Book|9|9|nine|9|-|-|B|DRAFT",
                        "Book|10|10|ten|10.5|2026-01-01|open|A|DRAFT",
                        "Assignment|10|B|10|B|3",
                        "Exchange rates|EUR|2026-01-02|EUR|2026-01-02|1.08",
                        "Holiday|2026-12-25|2026-12-25|Christmas",
                        "Product|1|1|plain",
                        "Product|2|2|service",
                        "Bundle|3|3|bundle|4",
                        "Offer|1|1|CHEAP|9.50 EUR|A (Genre A)|2026-01-01..open",
                        "Offer|2|2|n/a|no price|-|none");
    }

    @Test
    void seesTheFlushedChangesOfTheTransactionAndLeavesThePersistenceContextAlone() {
        List<String> lines = inTransaction(entityManager -> {
            Book book = entityManager.find(Book.class, 9L);
            book.setPrice(new BigDecimal("99"));
            book.touch();
            entityManager.persist(new Book(11L, "eleven", BigDecimal.ONE, null, null));
            Book ten = entityManager.getReference(Book.class, 10L);
            Genre genreB = entityManager.getReference(Genre.class, genreId("B"));

            Snapshot snapshot = Snapshots.take(entityManager, model);

            // a projection: the references stay unloaded (but genre A: the converter of Offer.genre gets it)
            assertThat(factory.getPersistenceUnitUtil().isLoaded(ten)).isFalse();
            assertThat(factory.getPersistenceUnitUtil().isLoaded(genreB)).isFalse();
            assertThat(entityManager.contains(book)).isTrue();
            return snapshot.lines().filter(line -> line.startsWith("Book|")).toList();
        });
        assertThat(lines)
                .containsExactly(
                        "Book|9|9|nine|99|-|-|B|DRAFT",
                        "Book|10|10|ten|10.5|2026-01-01|open|A|DRAFT",
                        "Book|11|11|eleven|1|-|-|-|DRAFT");
    }

    @Test
    void filtersByEntryAndByType() {
        SnapshotFilter onlyGenreA = SnapshotFilter.of(
                        Book.class, book -> book.getGenre().getCode().equals("A"))
                .and(SnapshotFilter.onlyTypes(Genre.class, Book.class));

        Snapshot snapshot = inTransaction(entityManager -> Snapshots.take(entityManager, model, onlyGenreA));

        assertThat(snapshot.lines())
                .containsExactly(
                        "Genre|A|A|Genre A",
                        "Genre|B|B|Genre B",
                        "Book|10|10|ten|10.5|2026-01-01|open|A|DRAFT");
    }

    @Test
    void aCriteriaRestrictionLetsTheDatabaseReadOnlyTheMatchingEntries() {
        List<Long> loaded = new java.util.ArrayList<>();
        SnapshotFilter filter = SnapshotFilter.<Book>where(
                        Book.class, (builder, book) -> builder.equal(book.get("genre").get("code"), "A"))
                .and(SnapshotFilter.of(Book.class, book -> loaded.add(book.getId())));

        Snapshot snapshot = inTransaction(entityManager -> Snapshots.take(entityManager, model, filter));

        assertThat(loaded).containsExactly(10L);
        assertThat(snapshot.lines().filter(line -> line.startsWith("Genre") || line.startsWith("Book")))
                .containsExactly(
                        "Genre|A|A|Genre A",
                        "Genre|B|B|Genre B",
                        "Book|10|10|ten|10.5|2026-01-01|open|A|DRAFT");
    }

    @Test
    void jpqlConditionsWithParametersAreCombined() {
        SnapshotFilter filter = SnapshotFilter.where(Book.class, "e.genre.code = :code", Map.of("code", "B"))
                .and(SnapshotFilter.where(Book.class, "e.price < :max and e.genre.code = :code", Map.of(
                        "max", new BigDecimal("100"), "code", "B")));

        Snapshot snapshot = inTransaction(entityManager -> Snapshots.take(entityManager, model, filter));

        assertThat(snapshot.lines().filter(line -> line.startsWith("Book|")))
                .containsExactly("Book|9|9|nine|9|-|-|B|DRAFT");
    }

    @Test
    void aRestrictionOfASuperClassAppliesToTheTablesOfItsSubclasses() {
        SnapshotFilter filter = SnapshotFilter.where(Product.class, "e.label <> 'plain'");

        Snapshot snapshot = inTransaction(entityManager -> Snapshots.take(entityManager, model, filter));

        assertThat(snapshot.lines().filter(line -> line.startsWith("Product|") || line.startsWith("Bundle|")))
                .containsExactly("Product|2|2|service", "Bundle|3|3|bundle|4");
    }

    @Test
    void misusedRestrictionsFail() {
        assertThatThrownBy(() -> inTransaction(entityManager ->
                        Snapshots.take(entityManager, model, SnapshotFilter.where(Service.class, "e.hours = '9-17'"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("the query restriction of " + Service.class.getName() + " applies to no table");
        assertThatThrownBy(() -> inTransaction(entityManager -> Snapshots.take(
                        entityManager,
                        model,
                        SnapshotFilter.where(Book.class, "e.id > 0")
                                .and(SnapshotFilter.<Book>where(
                                        Book.class, (builder, book) -> builder.isNotNull(book.get("id")))))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Book: its query restrictions mix Criteria restrictions and JPQL conditions;"
                        + " use one kind per table");
        assertThatThrownBy(() -> inTransaction(entityManager -> Snapshots.take(
                        entityManager,
                        model,
                        SnapshotFilter.where(Book.class, "e.name = :name", Map.of("name", "nine"))
                                .and(SnapshotFilter.where(Book.class, "e.name <> :name", Map.of("name", "ten"))))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Book: the query parameter name has two different values");
    }

    @Test
    void aJavaFilterLoadsTheEntitiesOfTheTablesItTests() {
        inTransaction(entityManager -> {
            Book ten = entityManager.getReference(Book.class, 10L);
            Holiday christmas = entityManager.getReference(Holiday.class, LocalDate.of(2026, 12, 25));

            Snapshots.take(entityManager, model, SnapshotFilter.of(Book.class, book -> true));

            assertThat(factory.getPersistenceUnitUtil().isLoaded(ten)).isTrue();
            assertThat(factory.getPersistenceUnitUtil().isLoaded(christmas)).isFalse();
            return null;
        });
    }

    @Test
    void manyEntries() {
        Jpa.inTransaction(factory, entityManager -> {
            Genre genre = entityManager
                    .createQuery("select g from Genre g where g.code = 'A'", Genre.class)
                    .getSingleResult();
            for (long id = 100; id < 150; id++) {
                entityManager.persist(new Book(id, "t" + id, BigDecimal.valueOf(id), null, genre));
            }
        });

        Snapshot snapshot = inTransaction(entityManager -> Snapshots.take(
                entityManager, model, SnapshotFilter.of(Book.class, book -> book.getGenre() != null)));

        assertThat(snapshot.lines().filter(line -> line.startsWith("Book|"))).hasSize(52);
        assertThat(snapshot.lines()).contains("Book|149|149|t149|149|-|-|A|DRAFT");
    }

    @Test
    void twoEntriesWithTheSameKeyFail() {
        Jpa.inTransaction(factory, entityManager -> {
            entityManager.persist(new Genre("A", "again"));
        });
        assertThatThrownBy(() -> inTransaction(entityManager -> Snapshots.take(entityManager, model)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Genre: two entries with the key A");
    }

    private Long genreId(String code) {
        try (EntityManager entityManager = factory.createEntityManager()) {
            return entityManager
                    .createQuery("select g.id from Genre g where g.code = :code", Long.class)
                    .setParameter("code", code)
                    .getSingleResult();
        }
    }

    private <T> T inTransaction(java.util.function.Function<EntityManager, T> work) {
        try (EntityManager entityManager = factory.createEntityManager()) {
            entityManager.getTransaction().begin();
            try {
                return work.apply(entityManager);
            } finally {
                entityManager.getTransaction().rollback();
            }
        }
    }
}
