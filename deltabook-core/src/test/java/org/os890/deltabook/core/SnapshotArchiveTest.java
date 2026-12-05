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
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.os890.deltabook.core.model.Author;
import org.os890.deltabook.core.model.Book;
import org.os890.deltabook.core.model.Genre;

class SnapshotArchiveTest {

    @TempDir
    Path directory;

    private EntityManagerFactory factory;

    private SnapshotModel model;

    @BeforeEach
    void start() {
        factory = Jpa.create("model");
        model = SnapshotModel.of(factory.getMetamodel());
        Jpa.inTransaction(factory, entityManager -> {
            Genre genre = new Genre("A", "Genre \"A\" ä\nnext line");
            entityManager.persist(genre);
            entityManager.persist(new Book(1L, "one", BigDecimal.ONE, null, genre));
            entityManager.persist(new Book(2L, "two", BigDecimal.TWO, null, genre));
            Author author = new Author(1L, "Ann");
            author.aliases().addAll(List.of("b", "a"));
            entityManager.persist(author);
        });
    }

    @AfterEach
    void stop() {
        factory.close();
    }

    @Test
    void aSavedSnapshotIsTheSameWhenLoaded() throws IOException {
        Path file = directory.resolve("now.deltabook");
        Snapshot snapshot = inTransaction(entityManager -> Snapshots.take(entityManager, model));

        Snapshots.save(snapshot, file);
        SnapshotSource loaded = Snapshots.load(file);

        assertThat(SnapshotDiff.of(snapshot, loaded).isEmpty()).isTrue();
        assertThat(SnapshotDiff.of(Snapshot.EMPTY, loaded)).isEqualTo(SnapshotDiff.full(snapshot));
        assertThat(loaded.size()).isEqualTo(snapshot.size());
        try (ZipFile zip = new ZipFile(file.toFile());
                InputStreamReader manifest = new InputStreamReader(
                        zip.getInputStream(zip.getEntry("manifest.json")), StandardCharsets.UTF_8)) {
            JsonObject json = Json.createReader(manifest).readObject();
            assertThat(json.getString("format")).isEqualTo("deltabook-snapshot");
            assertThat(json.getInt("version")).isEqualTo(1);
            assertThat(json.getJsonArray("tables")).hasSize(snapshot.tables().size());
        }
    }

    @Test
    void aSavedSnapshotComparesWithALaterOne() {
        Path file = directory.resolve("before.deltabook");
        List<SnapshotDiff> diffs = inTransaction(entityManager -> {
            Snapshot before = Snapshots.take(entityManager, model);
            Snapshots.save(before, file);
            entityManager.find(Book.class, 2L).setPrice(BigDecimal.TEN);
            entityManager.remove(entityManager.find(Book.class, 1L));
            entityManager.find(Author.class, 1L).aliases().add("c");
            Snapshot after = Snapshots.take(entityManager, model);
            return List.of(SnapshotDiff.of(before, after), SnapshotDiff.of(Snapshots.load(file), after));
        });

        assertThat(diffs.get(1)).isEqualTo(diffs.get(0));
        assertThat(diffs.get(1).toText())
                .contains("Book: 1 updated, 1 removed", "~ 2: price 2 -> 10", "aliases [a, b] -> [a, b, c]");
    }

    @Test
    void aFileThatIsNoSavedSnapshotFails() throws IOException {
        Path text = Files.writeString(directory.resolve("notes.txt"), "no zip");
        Path zip = directory.resolve("other.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("readme.txt"));
            out.closeEntry();
        }

        assertThatThrownBy(() -> Snapshots.load(text))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is no saved deltabook snapshot");
        assertThatThrownBy(() -> Snapshots.load(zip)).hasMessageContaining("(no manifest.json)");
    }

    @Test
    void changedColumnsAreNamedWhenComparing() {
        Snapshot before =
                new Snapshot(List.of(new SnapshotTable("Book", List.of(new Column("id", true)), new TreeMap<>())));
        Snapshot after = new Snapshot(List.of(new SnapshotTable(
                "Book", List.of(new Column("id", true), new Column("title", false)), new TreeMap<>())));

        assertThatThrownBy(() -> SnapshotDiff.of(before, after))
                .hasMessage("Book: the columns differ between the snapshots: [id] / [id, title]");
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
