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
package org.os890.deltabook.render;

import java.util.List;
import java.util.Objects;

/**
 * A table a {@link ReportContribution} adds, as text: rendered by each format (a block of rows in a workbook sheet, a
 * Markdown table).
 *
 * @param title the table's title, or empty for none
 * @param columns the column names
 * @param rows the rows, each with a text per column
 */
public record ReportTable(String title, List<String> columns, List<List<String>> rows) {

    public ReportTable {
        Objects.requireNonNull(title, "title");
        columns = List.copyOf(columns);
        rows = rows.stream().map(List::copyOf).toList();
        for (List<String> row : rows) {
            if (row.size() != columns.size()) {
                throw new IllegalArgumentException(title + ": a row of " + row.size() + " values for "
                        + columns.size() + " columns: " + row);
            }
        }
    }
}
