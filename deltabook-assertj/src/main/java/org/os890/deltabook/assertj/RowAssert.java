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
import org.os890.deltabook.core.Row;

/** Assertions of an added or removed entry. */
public class RowAssert extends AbstractAssert<RowAssert, Row> {

    private final List<Column> columns;

    public RowAssert(List<Column> columns, Row actual) {
        super(actual, RowAssert.class);
        this.columns = List.copyOf(columns);
    }

    /** The column has the text. */
    public RowAssert hasValue(String column, String value) {
        isNotNull();
        String actualValue = actual.values().get(Columns.index(columns, column, this::failWithMessage));
        if (!actualValue.equals(value)) {
            failWithMessage("Expected %s of <%s> to be <%s> but was <%s>", column, actual.key(), value, actualValue);
        }
        return this;
    }
}
