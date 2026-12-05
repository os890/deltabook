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

import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.excel.ColumnTags;

/**
 * What a renderer writes: the report of a business flow, a full report or a comparison.
 *
 * @param name the report's name (its files are named after a base name the caller chooses)
 * @param outcome {@code COMMITTED} or {@code ROLLED_BACK}
 * @param full whether it is a full report (every entry added)
 * @param diff the diff, or {@code null} (after a rollback)
 * @param errors the errors the business code reported
 * @param tags the second header row of the Excel diff reports, or {@code null}
 */
public record ReportContent(
        String name, String outcome, boolean full, SnapshotDiff diff, List<ReportError> errors, ColumnTags tags) {

    public ReportContent {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(outcome, "outcome");
        errors = List.copyOf(errors);
    }

    /** Whether there is anything to report: a change or an error. */
    public boolean hasContent() {
        return (diff != null && !diff.isEmpty()) || !errors.isEmpty();
    }
}
