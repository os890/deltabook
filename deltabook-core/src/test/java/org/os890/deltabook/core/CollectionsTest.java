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

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.os890.deltabook.core.model.Author;
import org.os890.deltabook.core.model.Genre;
import org.os890.deltabook.core.model.Validity;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.core.store.JsonFileSnapshotStore;
import org.os890.deltabook.core.store.MemorySnapshotStore;

class CollectionsTest {

    private static final SnapshotFilter AUTHORS = SnapshotFilter.onlyTypes(Author.class);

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
            Author ann = new Author(1L, "Ann");
            ann.aliases().addAll(List.of("b", "a", "10", "9"));
            ann.pseudonyms().addAll(List.of("zz", "aa"));
            ann.genres().addAll(List.of(b, a));
            ann.periods().add(new Validity(LocalDate.of(2026, 1, 1), null));
            ann.stays().add(new Validity(LocalDate.of(2025, 1, 1), null));
            ann.notes().add("not reported");
            entityManager.persist(ann);
            entityManager.persist(new Author(2L, "Bob"));
        });
    }

    @AfterEach
    void stop() {
        factory.close();
    }

    @Test
    void aReportedCollectionIsAColumnAndAnUnreportedOneIsNone() {
        assertThat(model.table(Author.class).orElseThrow().snapshotColumns())
                .extracting(Column::name)
                .containsExactly("id", "name", "aliases", "pseudonyms", "genre codes", "periods", "stays");
    }

    @Test
    void theElementsAreSortedOrInListOrder() {
        Snapshot snapshot = inTransaction(entityManager -> Snapshots.take(entityManager, model, AUTHORS));

        assertThat(snapshot.lines())
                .containsExactly(
                        "Author|1|1|Ann|[9, 10, a, b]|[zz, aa]|[A, B]|[2026-01-01..open]|[2025-01-01\\|open]",
                        "Author|2|2|Bob|[]|[]|[]|[]|[]");
    }

    @Test
    void aChangedCollectionIsAnUpdatedEntry() {
        SnapshotDiff diff = inTransaction(entityManager -> {
            Snapshot before = Snapshots.take(entityManager, model, AUTHORS);
            Author ann = entityManager.find(Author.class, 1L);
            ann.aliases().add("c");
            Collections.reverse(ann.pseudonyms());
            Author bob = entityManager.find(Author.class, 2L);
            bob.genres().add(entityManager.createQuery("select g from Genre g where g.code = 'B'", Genre.class)
                    .getSingleResult());
            return SnapshotDiff.of(before, Snapshots.take(entityManager, model, AUTHORS));
        });

        assertThat(diff.toText())
                .isEqualTo("""
                        Author: 2 updated
                          ~ 1: aliases [9, 10, a, b] -> [9, 10, a, b, c], pseudonyms [zz, aa] -> [aa, zz]
                          ~ 2: genre codes [] -> [B]""");
    }

    @Test
    void theQueryRestrictionsApplyToTheCollectionsToo() {
        SnapshotFilter jpql = AUTHORS.and(SnapshotFilter.where(Author.class, "e.name = 'Ann'"));
        SnapshotFilter criteria = AUTHORS.and(SnapshotFilter.<Author>where(
                Author.class, (builder, author) -> builder.equal(author.get("name"), "Ann")));

        for (SnapshotFilter filter : List.of(jpql, criteria)) {
            Snapshot snapshot = inTransaction(entityManager -> Snapshots.take(entityManager, model, filter));
            assertThat(snapshot.lines())
                    .containsExactly(
                            "Author|1|1|Ann|[9, 10, a, b]|[zz, aa]|[A, B]|[2026-01-01..open]|[2025-01-01\\|open]");
        }
    }

    @Test
    void theFileStoreKeepsTheCollectionTexts(@TempDir Path directory) {
        StoreSettings files = JsonFileSnapshotStore.settings(directory, 1);
        boolean same = inTransaction(entityManager -> {
            try (SnapshotSource memory = Snapshots.take(
                            entityManager, model, AUTHORS, new MemorySnapshotStore(), StoreSettings.NONE);
                    SnapshotSource stored =
                            Snapshots.take(entityManager, model, AUTHORS, new JsonFileSnapshotStore(), files)) {
                return SnapshotDiff.of(memory, stored).isEmpty() && stored.size() == 2;
            }
        });

        assertThat(same).isTrue();
    }

    private <T> T inTransaction(Function<EntityManager, T> work) {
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
