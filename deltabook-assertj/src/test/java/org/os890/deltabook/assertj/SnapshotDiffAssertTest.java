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
package org.os890.deltabook.assertj;

import static org.os890.deltabook.assertj.DeltabookAssertions.assertThat;
import static org.os890.deltabook.assertj.DeltabookAssertions.assertThatThrownBy;

import java.util.List;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.Snapshot;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.core.SnapshotTable;

class SnapshotDiffAssertTest {

    private static final List<Column> COLUMNS =
            List.of(new Column("sku", true), new Column("name", false), new Column("price", false));

    private final SnapshotDiff diff = SnapshotDiff.of(
            snapshot(row("A-100", "Apple", "0.50"), row("B-200", "Banana", "0.30")),
            snapshot(row("A-100", "Apple", "0.55"), row("D-400", "Date", "2.10")));

    @Test
    void passingAssertions() {
        assertThat(diff)
                .hasChanges()
                .hasCounts("Product", 1, 1, 1)
                .hasText("""
                        Product: 1 added, 1 updated, 1 removed
                          + D-400: sku=D-400, name=Date, price=2.10
                          ~ A-100: price 0.50 -> 0.55
                          - B-200: sku=B-200, name=Banana, price=0.30
                        """);
        assertThat(diff).entity("Product").hasAdded("D-400").hasUpdated("A-100").hasRemoved("B-200");
        assertThat(diff).entity("Product").updated("A-100")
                .hasChangedColumns("price")
                .hasChange("price", "0.50", "0.55");
        assertThat(diff).entity("Product").added("D-400").hasValue("name", "Date");
        assertThat(diff).entity("Product").removed("B-200").hasValue("price", "0.30");
        assertThat(SnapshotDiff.of(snapshot(), snapshot())).hasNoChanges().entity("Product").hasNoChanges();
    }

    @Test
    void failuresSayWhatIsDifferent() {
        assertThatThrownBy(() -> assertThat(diff).hasNoChanges())
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("Expected no changes but there are:")
                .hasMessageContaining("~ A-100: price 0.50 -> 0.55");
        assertThatThrownBy(() -> assertThat(diff).entity("Product").hasAdded("X-1"))
                .hasMessage("Expected Product to have the added entries [X-1] but it has [D-400]");
        assertThatThrownBy(() -> assertThat(diff).entity("Customer"))
                .hasMessage("Expected the diff to have the entity <Customer> but it has [Product]");
        assertThatThrownBy(() -> assertThat(diff).entity("Product").updated("A-100").hasChange("price", "0.50", "0.60"))
                .hasMessage("Expected price of <A-100> to change from <0.50> to <0.60> but it was <0.50> -> <0.55>");
        assertThatThrownBy(() -> assertThat(diff).entity("Product").added("D-400").hasValue("colour", "brown"))
                .hasMessage("Expected a column <colour> but the columns are [sku, name, price]");
        assertThatThrownBy(() -> assertThat(diff).hasText("Product: 1 added"))
                .hasMessageContaining("Expected the diff\nProduct: 1 added\n\nbut it was\nProduct: 1 added, 1 updated");
        assertThatThrownBy(() -> assertThat(diff).hasCounts("Product", 2, 1, 1))
                .hasMessage("Expected Product to have 2 added, 1 updated and 1 removed entries but it has 1, 1 and 1");
    }

    private static String[] row(String... values) {
        return values;
    }

    private static Snapshot snapshot(String[]... rows) {
        TreeMap<Key, List<String>> map = new TreeMap<>();
        for (String[] row : rows) {
            map.put(Key.of(row[0]), List.of(row));
        }
        return new Snapshot(List.of(new SnapshotTable("Product", COLUMNS, map)));
    }
}
