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

import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.SnapshotSource;

/**
 * Adds content to the reports of every format: sheets in front of a report, and reports of its own. Registered with
 * the {@link java.util.ServiceLoader} (a public class with a public no-argument constructor) and found by {@link
 * ReportContributions}; without one, the reports have no such content at all. The formats {@code excel} and {@code
 * markdown} render contributions; e.g. the module {@code deltabook-report-stats} adds a summary and an overview.
 * Implementations are stateless or thread-safe.
 */
public interface ReportContribution {

    /** Sheets in front of the report of the kind (which has entries), in this order; none by default. */
    default List<ReportSheet> leadingSheets(ReportKind kind, ReportContent report) {
        return List.of();
    }

    /** Reports of its own next to the report's added, updated, removed and errors reports; none by default. */
    default List<ExtraReport> reports(ReportContent report) {
        return List.of();
    }

    /**
     * Sheets in front of a streamed full report (its added report), from the snapshot's tables, since there is no
     * diff in memory; none by default.
     *
     * @param filter the entities of the report
     */
    default List<ReportSheet> leadingSheetsOfFull(String name, SnapshotSource snapshot, EntityFilter filter) {
        return List.of();
    }

    /** Reports of its own next to a streamed full report; none by default. */
    default List<ExtraReport> reportsOfFull(String name, SnapshotSource snapshot, EntityFilter filter) {
        return List.of();
    }
}
