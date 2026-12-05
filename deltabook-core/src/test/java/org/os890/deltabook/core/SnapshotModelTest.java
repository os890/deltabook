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

import jakarta.persistence.EntityManagerFactory;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import org.os890.deltabook.core.model.Book;
import org.os890.deltabook.core.model.Holiday;
import org.os890.deltabook.core.model.Note;

class SnapshotModelTest {

    private static EntityManagerFactory factory;

    private static SnapshotModel model;

    @BeforeAll
    static void start() {
        factory = Jpa.create("model");
        model = SnapshotModel.of(factory.getMetamodel());
    }

    @AfterAll
    static void stop() {
        factory.close();
    }

    @Test
    void reportedEntitiesInReportOrder() {
        assertThat(model.tables())
                .extracting(SnapshotModel.Table::name)
                .containsExactly(
                        "Genre",
                        "Book",
                        "Assignment",
                        "Exchange rates",
                        "Holiday",
                        "Product",
                        "Bundle",
                        "Offer",
                        "Contract",
                        "Author");
        assertThat(model.table(Note.class)).isEmpty();
    }

    @Test
    void businessKeyReplacesTheIdAndVersionIsNoColumn() {
        assertThat(columns("Genre")).isEqualTo("[code*, name]");
    }

    @Test
    void idKeyEmbeddedValueAndReference() {
        assertThat(columns("Book"))
                .isEqualTo("[id*, name, price, validity.from, validity.to, genre, status]");
        assertThat(model.table(Book.class)).isPresent();
    }

    @Test
    void referencesAsKey() {
        assertThat(columns("Assignment")).isEqualTo("[book*, genre*, weight]");
    }

    @Test
    void idClassGivesACompositeKey() {
        assertThat(columns("Exchange rates")).isEqualTo("[currency*, day*, value]");
    }

    @Test
    void propertyAccessAndNotReportedGetter() {
        assertThat(columns("Holiday")).isEqualTo("[day*, title]");
        assertThat(model.table(Holiday.class).orElseThrow().keyColumns()).isEqualTo(1);
    }

    @Test
    void subclassesWithoutAnnotationShareTheRootsColumns() {
        assertThat(columns("Product")).isEqualTo("[id*, label]");
        assertThat(columns("Bundle")).isEqualTo("[id*, label, size]");
    }

    @Test
    void anAttributeWithAConverterIsOneColumn() {
        assertThat(columns("Offer")).isEqualTo("[id*, title, price, genre, validity]");
    }

    @Test
    void columnNamesAndAnOrderScopedToTheEntity() {
        assertThat(columns("Contract"))
                .isEqualTo("[Jahr*, number*, Betrag, validity.from, validity.to, a, b, Kunde]");
    }

    @Test
    void misusedConvertersFailWithEveryProblem() {
        EntityManagerFactory broken = Jpa.create("broken");
        try {
            assertThatThrownBy(() -> SnapshotModel.of(broken.getMetamodel()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Broken.text: the converter org.os890.deltabook.core.model.Money accepts "
                            + "java.math.BigDecimal, not java.lang.String")
                    .hasMessageContaining("Broken: first and second have the same order 5")
                    .hasMessageNotContaining("Broken.label:")
                    .hasMessageContaining("Broken.other: the converter org.os890.deltabook.core.broken.NoConstructor "
                            + "has no constructor without arguments")
                    .hasMessageNotContaining("Broken.fine")
                    .hasMessageContaining("Broken.labels is a map, which a snapshot cannot read")
                    .hasMessageContaining("Broken.codes is a collection, which cannot be a key attribute")
                    .hasMessageContaining("Broken.place.tags is a collection in an embeddable");
        } finally {
            broken.close();
        }
    }

    @Test
    void theAcceptedTypeIsResolvedThroughGenericSuperclasses() {
        assertThat(SnapshotModel.acceptedType(org.os890.deltabook.core.model.Period.class))
                .isEqualTo(org.os890.deltabook.core.model.Validity.class);
        assertThat(SnapshotModel.acceptedType(org.os890.deltabook.api.DefaultReportConverter.class))
                .isEqualTo(Object.class);
    }

    @Test
    void aCycleOfKeysFails() {
        EntityManagerFactory cycle = Jpa.create("cycle");
        try {
            assertThatThrownBy(() -> SnapshotModel.of(cycle.getMetamodel()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("the keys form a cycle");
        } finally {
            cycle.close();
        }
    }

    private static String columns(String table) {
        return model.tables().stream()
                .filter(candidate -> candidate.name().equals(table))
                .findFirst()
                .orElseThrow()
                .snapshotColumns()
                .stream()
                .map(column -> column.name() + (column.key() ? "*" : ""))
                .toList()
                .toString();
    }
}
