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

import java.util.List;
import java.util.Objects;

/**
 * What changed for one entity, every list in key order.
 *
 * @param entity the entity's report name
 * @param columns the columns, the key columns first
 * @param added entries only in the snapshot after
 * @param removed entries only in the snapshot before
 * @param updated entries in both with different values
 * @param entriesBefore the entity's entries in the snapshot before
 * @param entriesAfter the entity's entries in the snapshot after
 */
public record EntityDiff(
        String entity,
        List<Column> columns,
        List<Row> added,
        List<Row> removed,
        List<UpdatedRow> updated,
        int entriesBefore,
        int entriesAfter) {

    public EntityDiff {
        Objects.requireNonNull(entity, "entity");
        columns = List.copyOf(columns);
        added = List.copyOf(added);
        removed = List.copyOf(removed);
        updated = List.copyOf(updated);
    }

    public boolean isEmpty() {
        return added.isEmpty() && removed.isEmpty() && updated.isEmpty();
    }
}
