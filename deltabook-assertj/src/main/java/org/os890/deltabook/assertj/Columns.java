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

import org.os890.deltabook.core.Column;

/** The column of a name, or a failed assertion. */
final class Columns {

    /** Fails an assertion with a message and its arguments. */
    @FunctionalInterface
    interface Failure {
        void fail(String message, Object... arguments);
    }

    private Columns() {}

    static int index(List<Column> columns, String name, Failure failure) {
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).name().equals(name)) {
                return i;
            }
        }
        failure.fail("Expected a column <%s> but the columns are %s",
                name, columns.stream().map(Column::name).toList());
        throw new AssertionError("unreachable");
    }
}
