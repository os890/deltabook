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
 * A sheet a {@link ReportContribution} adds: its tables, one below the other (in Markdown: a section).
 *
 * @param name the sheet's name (a valid workbook sheet name: at most 31 characters, none of {@code []:*?/\})
 * @param tables the tables
 */
public record ReportSheet(String name, List<ReportTable> tables) {

    public ReportSheet {
        Objects.requireNonNull(name, "name");
        tables = List.copyOf(tables);
    }
}
