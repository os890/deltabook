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
import java.util.Locale;

/** The kinds of reports: one workbook, or one file, each in every format. */
public enum ReportKind {

    /** Entries only in the snapshot after. */
    ADDED,

    /** Entries in both snapshots with different values: an old and a new row each, the changed cells highlighted. */
    UPDATED,

    /** Entries only in the snapshot before. */
    REMOVED,

    /** The errors the business code reported. */
    ERRORS;

    /** The lower-case name, e.g. for file names ({@code added}). */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * Whether the report of this kind has entries: added, updated or removed ones of the diff (none without a diff),
     * errors of the errors.
     *
     * @param diff the diff, or {@code null} (e.g. after a rollback)
     */
    public boolean hasContent(SnapshotDiff diff, List<ReportError> errors) {
        return switch (this) {
            case ADDED -> diff != null && diff.hasAdded();
            case UPDATED -> diff != null && diff.hasUpdated();
            case REMOVED -> diff != null && diff.hasRemoved();
            case ERRORS -> !errors.isEmpty();
        };
    }
}
