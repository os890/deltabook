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

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import org.os890.deltabook.core.spi.SnapshotStore;
import org.os890.deltabook.core.spi.SnapshotStores;
import org.os890.deltabook.core.spi.SnapshotWriter;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.core.store.JsonFileSnapshotStore;
import org.os890.deltabook.core.store.MemorySnapshotStore;

class SnapshotStoresTest {

    @Test
    void theBuiltInStoresAreFoundByTheServiceLoader() {
        assertThat(SnapshotStores.available(List.of())).containsKeys("memory", "file");
        assertThat(SnapshotStores.chosen(StoreSettings.NONE, List.of())).isInstanceOf(MemorySnapshotStore.class);
        assertThat(SnapshotStores.chosen(StoreSettings.of(Map.of(StoreSettings.STORE, " file ")), List.of()))
                .isInstanceOf(JsonFileSnapshotStore.class);
    }

    @Test
    void aGivenStoreWinsOverTheServiceLoadersOfTheSameName() {
        SnapshotStore own = new MemorySnapshotStore() {};
        assertThat(SnapshotStores.named("memory", List.of(own))).isSameAs(own);
    }

    @Test
    void anUnknownStoreNamesTheOnesThereAre() {
        assertThatThrownBy(() -> SnapshotStores.named("db", List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("no snapshot store named 'db' (deltabook.snapshot.storage); there are [memory, file]");
    }

    @Test
    void theDiffChecksTheOrderAndTheKeysOfAStore() {
        List<Column> columns = List.of(new Column("id", true));
        SnapshotSource unordered = () -> List.of(table(columns, "2", "1"));
        SnapshotSource duplicate = () -> List.of(table(columns, "1", "1"));
        SnapshotSource empty = () -> List.of();

        assertThatThrownBy(() -> SnapshotDiff.of(empty, unordered))
                .hasMessage("A: the snapshot store returned 1 after 2, not in key order");
        assertThatThrownBy(() -> SnapshotDiff.of(duplicate, empty)).hasMessage("A: two entries with the key 1");
    }

    @Test
    void anAbortedWriterIsEmpty() {
        SnapshotWriter writer = new MemorySnapshotStore().begin(StoreSettings.NONE);
        writer.table("A", List.of(new Column("id", true))).finish();
        writer.abort();
        assertThat(writer.finish().tables()).isEmpty();
    }

    /** A store's table that returns the keys as given (in whatever order). */
    private static TableSource table(List<Column> columns, String... keys) {
        return new TableSource() {
            @Override
            public String entity() {
                return "A";
            }

            @Override
            public List<Column> columns() {
                return columns;
            }

            @Override
            public int size() {
                return keys.length;
            }

            @Override
            public RowCursor cursor() {
                java.util.Iterator<String> next = List.of(keys).iterator();
                return new RowCursor() {
                    @Override
                    public boolean hasNext() {
                        return next.hasNext();
                    }

                    @Override
                    public Row next() {
                        String key = next.next();
                        return new Row(Key.of(key), List.of(key));
                    }

                    @Override
                    public void close() {}
                };
            }
        };
    }
}
