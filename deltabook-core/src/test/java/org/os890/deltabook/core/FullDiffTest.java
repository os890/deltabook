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

import java.math.BigDecimal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.os890.deltabook.core.model.Book;
import org.os890.deltabook.core.model.Genre;
import org.os890.deltabook.core.model.Note;

class FullDiffTest {

    private EntityManagerFactory factory;

    private SnapshotModel model;

    @BeforeEach
    void start() {
        factory = Jpa.create("model");
        model = SnapshotModel.of(factory.getMetamodel());
        Jpa.inTransaction(factory, entityManager -> {
            Genre genre = new Genre("A", "Genre A");
            entityManager.persist(genre);
            entityManager.persist(new Book(1L, "one", BigDecimal.ONE, null, genre));
            entityManager.persist(new Book(2L, "two", BigDecimal.TWO, null, genre));
            entityManager.persist(new Note("not reported"));
        });
    }

    @AfterEach
    void stop() {
        factory.close();
    }

    @Test
    void everyEntryIsAddedAlsoOutsideOfATransaction() {
        try (EntityManager entityManager = factory.createEntityManager()) {
            SnapshotDiff full = SnapshotDiff.full(Snapshots.take(entityManager, model));

            assertThat(full.hasUpdated()).isFalse();
            assertThat(full.hasRemoved()).isFalse();
            assertThat(full.toText())
                    .isEqualTo("""
                            Genre: 1 added
                              + A: code=A, name=Genre A
                            Book: 2 added
                              + 1: id=1, name=one, price=1, validity.from=-, validity.to=-, genre=A, status=DRAFT
                              + 2: id=2, name=two, price=2, validity.from=-, validity.to=-, genre=A, status=DRAFT""");
        }
    }

    @Test
    void theFullDiffOfChosenEntitiesReadsOnlyTheirTables() {
        try (EntityManager entityManager = factory.createEntityManager()) {
            EntityFilter books = EntityFilter.of(Book.class);
            Snapshot snapshot = Snapshots.take(entityManager, model, SnapshotFilter.tables(books));

            assertThat(snapshot.tables()).extracting(SnapshotTable::entity).containsExactly("Book");
            assertThat(SnapshotDiff.full(snapshot, books).counts())
                    .containsExactly(new SnapshotDiff.Counts("Book", 2, 0, 0));
            assertThat(SnapshotDiff.full(Snapshots.take(entityManager, model), books))
                    .isEqualTo(SnapshotDiff.full(snapshot));
        }
    }
}
