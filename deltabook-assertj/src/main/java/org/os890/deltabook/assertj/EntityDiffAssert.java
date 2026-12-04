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

import java.util.List;
import java.util.function.Function;

import org.assertj.core.api.AbstractAssert;

import org.os890.deltabook.core.EntityDiff;
import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.Row;
import org.os890.deltabook.core.UpdatedRow;

/**
 * Assertions of the diff of one entity. Keys are given as their text: the key's parts joined by {@code |} ({@code
 * "4711"}, {@code "10|A"}).
 */
public class EntityDiffAssert extends AbstractAssert<EntityDiffAssert, EntityDiff> {

    public EntityDiffAssert(EntityDiff actual) {
        super(actual, EntityDiffAssert.class);
    }

    /** Exactly these entries were added (in key order). */
    public EntityDiffAssert hasAdded(String... keys) {
        return hasKeys("added", actual.added(), Row::key, keys);
    }

    /** Exactly these entries were updated (in key order). */
    public EntityDiffAssert hasUpdated(String... keys) {
        return hasKeys("updated", actual.updated(), UpdatedRow::key, keys);
    }

    /** Exactly these entries were removed (in key order). */
    public EntityDiffAssert hasRemoved(String... keys) {
        return hasKeys("removed", actual.removed(), Row::key, keys);
    }

    /** Nothing changed for the entity. */
    public EntityDiffAssert hasNoChanges() {
        return hasAdded().hasUpdated().hasRemoved();
    }

    /** The added entry. */
    public RowAssert added(String key) {
        return new RowAssert(actual.columns(), find("added", actual.added(), Row::key, key));
    }

    /** The removed entry. */
    public RowAssert removed(String key) {
        return new RowAssert(actual.columns(), find("removed", actual.removed(), Row::key, key));
    }

    /** The updated entry. */
    public UpdatedRowAssert updated(String key) {
        return new UpdatedRowAssert(actual.columns(), find("updated", actual.updated(), UpdatedRow::key, key));
    }

    private <R> EntityDiffAssert hasKeys(String kind, List<R> rows, Function<R, Key> keyOf, String... keys) {
        isNotNull();
        List<String> actualKeys = rows.stream().map(row -> keyOf.apply(row).toString()).toList();
        if (!actualKeys.equals(List.of(keys))) {
            failWithMessage("Expected %s to have the %s entries %s but it has %s",
                    actual.entity(), kind, List.of(keys), actualKeys);
        }
        return this;
    }

    private <R> R find(String kind, List<R> rows, Function<R, Key> keyOf, String key) {
        isNotNull();
        return rows.stream()
                .filter(row -> keyOf.apply(row).toString().equals(key))
                .findFirst()
                .orElseGet(() -> {
                    failWithMessage("Expected %s to have the %s entry <%s> but it has %s", actual.entity(), kind, key,
                            rows.stream().map(row -> keyOf.apply(row).toString()).toList());
                    return null;
                });
    }
}
