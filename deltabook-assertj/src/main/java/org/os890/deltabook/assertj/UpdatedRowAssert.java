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

import org.assertj.core.api.AbstractAssert;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.UpdatedRow;

/** Assertions of an updated entry. */
public class UpdatedRowAssert extends AbstractAssert<UpdatedRowAssert, UpdatedRow> {

    private final List<Column> columns;

    public UpdatedRowAssert(List<Column> columns, UpdatedRow actual) {
        super(actual, UpdatedRowAssert.class);
        this.columns = List.copyOf(columns);
    }

    /** Exactly these columns changed (in column order). */
    public UpdatedRowAssert hasChangedColumns(String... names) {
        isNotNull();
        List<String> changed = actual.changedColumns().stream()
                .map(index -> columns.get(index).name())
                .toList();
        if (!changed.equals(List.of(names))) {
            failWithMessage("Expected the changed columns of <%s> to be %s but were %s",
                    actual.key(), List.of(names), changed);
        }
        return this;
    }

    /** The column changed from the old to the new text. */
    public UpdatedRowAssert hasChange(String column, String oldValue, String newValue) {
        isNotNull();
        int index = Columns.index(columns, column, this::failWithMessage);
        String before = actual.oldValues().get(index);
        String after = actual.newValues().get(index);
        if (!before.equals(oldValue) || !after.equals(newValue)) {
            failWithMessage("Expected %s of <%s> to change from <%s> to <%s> but it was <%s> -> <%s>",
                    column, actual.key(), oldValue, newValue, before, after);
        }
        return this;
    }
}
