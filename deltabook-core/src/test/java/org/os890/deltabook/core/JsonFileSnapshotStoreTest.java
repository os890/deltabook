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

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.os890.deltabook.core.model.Book;
import org.os890.deltabook.core.model.Genre;
import org.os890.deltabook.core.spi.SnapshotStore;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.core.store.JsonFileSnapshot;
import org.os890.deltabook.core.store.JsonFileSnapshotStore;
import org.os890.deltabook.core.store.JsonFileTable;
import org.os890.deltabook.core.store.MemorySnapshotStore;

class JsonFileSnapshotStoreTest {

    private static final SnapshotStore MEMORY = new MemorySnapshotStore();

    private static final SnapshotStore FILE = new JsonFileSnapshotStore();

    @TempDir
    Path directory;

    private EntityManagerFactory factory;

    private SnapshotModel model;

    @BeforeEach
    void start() {
        factory = Jpa.create("model");
        model = SnapshotModel.of(factory.getMetamodel());
        Jpa.inTransaction(factory, entityManager -> {
            Genre a = new Genre("A", "Genre \"A\"");
            Genre b = new Genre("B", "Grüppe\nB");
            entityManager.persist(a);
            entityManager.persist(b);
            for (long id = 1; id <= 20; id++) {
                entityManager.persist(new Book(id, "book " + id, BigDecimal.valueOf(id), null, id % 2 == 0 ? a : b));
            }
        });
    }

    @AfterEach
    void stop() {
        factory.close();
    }

    @Test
    void filesAndMemoryGiveTheSameDiff() {
        StoreSettings files = JsonFileSnapshotStore.settings(directory, 3);
        List<SnapshotDiff> diffs = inTransaction(entityManager -> {
            try (SnapshotSource memoryBefore = take(entityManager, MEMORY, StoreSettings.NONE);
                    SnapshotSource fileBefore = take(entityManager, FILE, files)) {
                entityManager.find(Book.class, 4L).setPrice(new BigDecimal("44"));
                entityManager.remove(entityManager.find(Book.class, 7L));
                entityManager.persist(new Book(21L, "book \"21\" ä\n", BigDecimal.TEN, null, null));
                try (SnapshotSource memoryAfter = take(entityManager, MEMORY, StoreSettings.NONE);
                        SnapshotSource fileAfter = take(entityManager, FILE, files)) {
                    assertThat(fileAfter).isInstanceOf(JsonFileSnapshot.class);
                    assertThat(fileAfter.size()).isEqualTo(memoryAfter.size());
                    return List.of(
                            SnapshotDiff.of(memoryBefore, memoryAfter),
                            SnapshotDiff.of(fileBefore, fileAfter),
                            SnapshotDiff.of(memoryBefore, fileAfter));
                }
            }
        });

        assertThat(diffs.get(1)).isEqualTo(diffs.get(0));
        assertThat(diffs.get(2)).isEqualTo(diffs.get(0));
        assertThat(diffs.get(0).toText())
                .isEqualTo("""
                        Book: 1 added, 1 updated, 1 removed
                          + 21: id=21, name=book "21" ä
                        , price=10, validity.from=-, validity.to=-, genre=-, status=DRAFT
                          ~ 4: price 4 -> 44
                          - 7: id=7, name=book 7, price=7, validity.from=-, validity.to=-, genre=B, status=DRAFT""");
        assertThat(directory).isEmptyDirectory();
    }

    @Test
    void theFilesAreSortedJsonAndDeletedOnClose() throws IOException {
        JsonFileSnapshot snapshot = (JsonFileSnapshot) inTransaction(entityManager ->
                Snapshots.take(entityManager, model, SnapshotFilter.onlyTypes(Book.class, Genre.class),
                        FILE, JsonFileSnapshotStore.settings(directory, 4)));

        assertThat(snapshot.directory()).startsWith(directory);
        try (Stream<Path> files = Files.list(snapshot.directory())) {
            assertThat(files.map(file -> file.getFileName().toString()).sorted())
                    .containsExactly("table-0.json", "table-1.json");
        }
        JsonFileTable books = snapshot.tables().get(1);
        assertThat(books.size()).isEqualTo(20);
        try (Reader reader = Files.newBufferedReader(books.file())) {
            JsonObject json = Json.createReader(reader).readObject();
            assertThat(json.getString("entity")).isEqualTo("Book");
            assertThat(json.getJsonArray("columns").getJsonObject(0).getString("name")).isEqualTo("id");
            assertThat(json.getJsonArray("columns").getJsonObject(0).getBoolean("key")).isTrue();
            assertThat(json.getJsonArray("rows")).hasSize(20);
            assertThat(json.getJsonArray("rows").getJsonArray(1).getString(0)).isEqualTo("2");
        }
        try (RowCursor rows = books.cursor()) {
            assertThat(rows.next().key()).isEqualTo(Key.of("1"));
            assertThat(rows.next().key()).isEqualTo(Key.of("2"));
        }

        snapshot.close();

        assertThat(directory).isEmptyDirectory();
    }

    @Test
    void twoEntriesWithTheSameKeyInDifferentChunksFailAndLeaveNoFiles() {
        Jpa.inTransaction(factory, entityManager -> entityManager.persist(new Genre("A", "again")));

        assertThatThrownBy(() -> inTransaction(entityManager ->
                        Snapshots.take(entityManager, model, SnapshotFilter.onlyTypes(Genre.class),
                                FILE, JsonFileSnapshotStore.settings(directory, 1))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Genre: two entries with the key A");
        assertThat(directory).isEmptyDirectory();
    }

    @Test
    void atLeastOneEntryPerChunk() {
        assertThatThrownBy(() -> FILE.begin(JsonFileSnapshotStore.settings(directory, 0)))
                .hasMessage("deltabook.snapshot.chunk-rows must be at least 1, not 0");
    }

    private SnapshotSource take(EntityManager entityManager, SnapshotStore store, StoreSettings settings) {
        return Snapshots.take(entityManager, model, SnapshotFilter.ALL, store, settings);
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
