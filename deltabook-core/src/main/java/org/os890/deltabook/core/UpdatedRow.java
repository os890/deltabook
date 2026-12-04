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
 * An entry present before and after with different values.
 *
 * @param key the entry's key
 * @param oldValues values before
 * @param newValues values after
 * @param changedColumns indexes of the columns whose values differ, ascending
 */
public record UpdatedRow(Key key, List<String> oldValues, List<String> newValues, List<Integer> changedColumns) {

    public UpdatedRow {
        Objects.requireNonNull(key, "key");
        oldValues = List.copyOf(oldValues);
        newValues = List.copyOf(newValues);
        changedColumns = List.copyOf(changedColumns);
    }
}
