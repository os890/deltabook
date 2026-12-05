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
import java.util.function.Function;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.os890.deltabook.core.groups.Book;
import org.os890.deltabook.core.groups.Genre;
import org.os890.deltabook.core.groups.Person;
import org.os890.deltabook.core.groups.Review;
import org.os890.deltabook.core.groups.Shelf;

class GroupsTest {

    private EntityManagerFactory factory;

    private SnapshotModel model;

    @BeforeEach
    void start() {
        factory = Jpa.create("groups");
        model = SnapshotModel.of(factory.getMetamodel());
        Jpa.inTransaction(factory, entityManager -> {
            Shelf front = new Shelf("S1", "Front", "top", "new");
            Genre fantasy = new Genre("A", "Fantasy", front);
            Genre classics = new Genre("B", "Classics", null);
            Person ann = new Person(1L, "Ann", "AN");
            Person bob = new Person(2L, "Bob", "BO");
            Book emma = new Book(2L, "Emma", new BigDecimal("20"), fantasy, bob, null);
            Book dune = new Book(10L, "Dune", new BigDecimal("10"), fantasy, ann, bob);
            Book faust = new Book(3L, "Faust", new BigDecimal("30"), classics, null, null);
            List.of(front, fantasy, classics, new Genre("C", "Empty", null), ann, bob, emma, dune, faust)
                    .forEach(entityManager::persist);
            entityManager.persist(new Review(1L, "great", dune));
        });
    }

    @AfterEach
    void stop() {
        factory.close();
    }

    @Test
    void otherEntitiesAddColumnsAlongTheRelationshipsThatFollowTheGroup() {
        assertThat(columns(Book.class))
                .containsExactly(
                        "id", "title", "price", "genre", // its own columns (author and editor are only followed)
                        "Genre.code", "name", // the genre's (addPrefix on the code)
                        "Person[author].name", "Person.initials", // the author's: the person's preferred path
                        "Person[editor].name", // the editor's: only the name, useAsMultiColumn
                        "label", "tags"); // the shelf's, through the genre: a value and a collection
    }

    @Test
    void aRelationshipIsFollowedOnlyForTheGroupsItNames() {
        // the review follows its book for its own sheet; the book follows its genre and people for the books' sheet
        assertThat(columns(Review.class)).containsExactly("id", "text", "book", "title");
    }

    @Test
    void theAddedColumnsHaveTheValuesOfTheReachedEntries() {
        Snapshot snapshot = inTransaction(entityManager -> Snapshots.take(entityManager, model));

        assertThat(snapshot.lines())
                .containsExactly(
                        "Genre|A|A|Fantasy|[Emma, Dune]|[20, 10]",
                        "Genre|B|B|Classics|[Faust]|[30]",
                        "Genre|C|C|Empty|[]|[]",
                        "Book|2|2|Emma|20|A|A|Fantasy|Bob|BO|-|Front|[new, top]",
                        "Book|3|3|Faust|30|B|B|Classics|-|-|-|-|[]",
                        "Book|10|10|Dune|10|A|A|Fantasy|Ann|AN|Bob|Front|[new, top]",
                        "Review|1|1|great|10|Dune");
    }

    @Test
    void alongAToManyRelationshipEachColumnListsTheReachedEntriesInKeyOrder() {
        assertThat(columns(Genre.class)).containsExactly("code", "name", "title", "price");

        SnapshotFilter genres = SnapshotFilter.onlyTypes(Genre.class);
        SnapshotFilter jpql = genres.and(SnapshotFilter.where(Genre.class, "e.code = 'A'"));
        SnapshotFilter criteria = genres.and(SnapshotFilter.<Genre>where(
                Genre.class, (builder, genre) -> builder.equal(genre.get("code"), "A")));
        for (SnapshotFilter filter : List.of(jpql, criteria)) {
            Snapshot snapshot = inTransaction(entityManager -> Snapshots.take(entityManager, model, filter));
            assertThat(snapshot.lines()).containsExactly("Genre|A|A|Fantasy|[Emma, Dune]|[20, 10]");
        }
    }

    @Test
    void aChangedValueUpdatesTheEntriesOfEverySheetItIsAddedTo() {
        SnapshotDiff diff = inTransaction(entityManager -> {
            Snapshot before = Snapshots.take(entityManager, model);
            entityManager.createQuery("select g from Genre g where g.code = 'A'", Genre.class)
                    .getSingleResult()
                    .setName("Sci-Fi");
            entityManager.find(Book.class, 10L).setTitle("Dune II");
            return SnapshotDiff.of(before, Snapshots.take(entityManager, model));
        });

        assertThat(diff.toText())
                .isEqualTo("""
                        Genre: 1 updated
                          ~ A: name Fantasy -> Sci-Fi, title [Emma, Dune] -> [Emma, Dune II]
                        Book: 2 updated
                          ~ 2: name Fantasy -> Sci-Fi
                          ~ 10: title Dune -> Dune II, name Fantasy -> Sci-Fi
                        Review: 1 updated
                          ~ 1: title Dune -> Dune II""");
    }

    @Test
    void misplacedGroupsAndFollowsFailWithEveryProblem() {
        EntityManagerFactory broken = Jpa.create("groups-broken");
        try {
            String marks = "org.os890.deltabook.core.groupsbroken.Marks$";
            assertThatThrownBy(() -> SnapshotModel.of(broken.getMetamodel()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Alpha.a: addPrefix needs a group")
                    .hasMessageContaining("Alpha.b: follow is only for a relationship to an entity")
                    .hasMessageContaining("Alpha.c is added to its own entity's sheet: use @Reported without a group")
                    .hasMessageContaining("Alpha.d: no reported entity has the group " + marks + "Unknown")
                    .hasMessageContaining("Alpha.e has two @Reported without a group")
                    .hasMessageContaining("Alpha.beta: no reported entity has the group " + marks + "Unknown")
                    .hasMessageContaining("Delta.gamma: follow = true without a group is for its own entity's sheet,"
                            + " which Delta has not; set the group of the sheet to follow it for")
                    .hasMessageContaining("Beta: the group " + marks + "Same is already Alpha's")
                    .hasMessageContaining("Alpha.g: useAsMultiColumn needs a group")
                    .hasMessageContaining("Alpha.h: a @Reported(follow = true) only follows; name, order, converter,"
                            + " nullText, addPrefix and useAsMultiColumn belong to another @Reported")
                    .hasMessageContaining(
                            "Beta: addPrefix, useAsMultiColumn and follow are for attributes, not for the entity")
                    .hasMessageContaining("Delta → Gamma: the collection tags can be added to another sheet only"
                            + " along to-one relationships")
                    .hasMessageContaining("Beta.f: no path from the entity of the group"
                            + " org.os890.deltabook.core.groupsbroken.Gamma along relationships that follow it");
        } finally {
            broken.close();
        }
    }

    private List<String> columns(Class<?> type) {
        return model.table(type).orElseThrow().snapshotColumns().stream().map(Column::name).toList();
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
