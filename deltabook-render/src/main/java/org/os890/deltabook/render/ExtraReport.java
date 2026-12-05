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
 * A report a {@link ReportContribution} adds next to the added, updated, removed and errors reports: a file of its own
 * in each format ({@code <base>-<id>.xlsx}, {@code <base>-<id>.md}).
 *
 * @param id the report's id, in its file name (e.g. {@code overview})
 * @param sheets its sheets
 */
public record ExtraReport(String id, List<ReportSheet> sheets) {

    public ExtraReport {
        Objects.requireNonNull(id, "id");
        sheets = List.copyOf(sheets);
    }
}
