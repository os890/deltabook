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
import java.util.List;
import java.util.TreeMap;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.Test;

import org.os890.deltabook.core.model.Book;
import org.os890.deltabook.core.model.Bundle;
import org.os890.deltabook.core.model.Genre;
import org.os890.deltabook.core.model.Note;
import org.os890.deltabook.core.model.Product;
import org.os890.deltabook.core.model.Rate;
import org.os890.deltabook.core.model.Service;

class EntityFilterTest {

    @Test
    void aClassStandsForItsTable() {
        assertThat(EntityFilter.tableName(Book.class)).isEqualTo("Book");
        assertThat(EntityFilter.tableName(Rate.class)).isEqualTo("Exchange rates");
        assertThat(EntityFilter.tableName(Service.class)).isEqualTo("Product");
        assertThat(EntityFilter.tableName(Bundle.class)).isEqualTo("Bundle");
        assertThatThrownBy(() -> EntityFilter.of(Note.class))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Note is no reported entity");
    }

    @Test
    void onlyExcludingAndBoth() {
        EntityFilter books = EntityFilter.of(Book.class, Genre.class);
        EntityFilter noGenres = EntityFilter.excluding(Genre.class);

        assertThat(books.includes(Book.class)).isTrue();
        assertThat(books.includes("Exchange rates")).isFalse();
        assertThat(noGenres.includes(Rate.class)).isTrue();
        assertThat(noGenres.includes(Genre.class)).isFalse();
        assertThat(books.and(noGenres).includes(Book.class)).isTrue();
        assertThat(books.and(noGenres).includes(Genre.class)).isFalse();
        // exact tables: a reported subclass is listed separately
        assertThat(EntityFilter.of(Product.class).includes(Bundle.class)).isFalse();
        assertThat(EntityFilter.of(Service.class).includes(Product.class)).isTrue();
    }

    @Test
    void theDiffOfTheFilteredEntitiesOnly() {
        EntityManagerFactory factory = Jpa.create("model");
        try {
            SnapshotModel model = SnapshotModel.of(factory.getMetamodel());
            Jpa.inTransaction(factory, entityManager -> {
                Genre genre = new Genre("A", "Genre A");
                entityManager.persist(genre);
                entityManager.persist(new Book(1L, "one", BigDecimal.ONE, null, genre));
            });
            try (EntityManager entityManager = factory.createEntityManager()) {
                entityManager.getTransaction().begin();
                Snapshot before = Snapshots.take(entityManager, model);
                entityManager.find(Book.class, 1L).setPrice(BigDecimal.TEN);
                entityManager.createQuery("select g from Genre g", Genre.class).getSingleResult().setName("renamed");
                entityManager.persist(new Rate("EUR", java.time.LocalDate.of(2026, 1, 1), BigDecimal.ONE));
                Snapshot after = Snapshots.take(entityManager, model);
                entityManager.getTransaction().rollback();

                SnapshotDiff all = SnapshotDiff.of(before, after);
                SnapshotDiff books = SnapshotDiff.of(before, after, EntityFilter.of(Book.class));

                assertThat(all.counts().stream().filter(counts -> counts.added() + counts.updated() > 0))
                        .extracting(SnapshotDiff.Counts::entity)
                        .containsExactly("Genre", "Book", "Exchange rates");
                assertThat(books.entities()).extracting(EntityDiff::entity).containsExactly("Book");
                assertThat(all.filter(EntityFilter.of(Book.class))).isEqualTo(books);
                assertThat(all.filter(EntityFilter.excluding(Book.class)).entities())
                        .extracting(EntityDiff::entity)
                        .doesNotContain("Book")
                        .contains("Genre", "Exchange rates");
            }
        } finally {
            factory.close();
        }
    }

    @Test
    void theTablesOutsideTheFilterAreNotRead() {
        List<Column> columns = List.of(new Column("id", true));
        TableSource unreadable = new TableSource() {
            @Override
            public String entity() {
                return "Genre";
            }

            @Override
            public List<Column> columns() {
                return columns;
            }

            @Override
            public int size() {
                return 0;
            }

            @Override
            public RowCursor cursor() {
                throw new AssertionError("a table outside the filter is read");
            }
        };
        TreeMap<Key, List<String>> rows = new TreeMap<>();
        rows.put(Key.of("1"), List.of("1"));
        SnapshotSource before = () -> List.of(unreadable, new SnapshotTable("Book", columns, new TreeMap<>()));
        SnapshotSource after = () -> List.of(unreadable, new SnapshotTable("Book", columns, rows));

        assertThat(SnapshotDiff.of(before, after, EntityFilter.of(Book.class)).toText())
                .isEqualTo("Book: 1 added\n  + 1: id=1");
    }
}
