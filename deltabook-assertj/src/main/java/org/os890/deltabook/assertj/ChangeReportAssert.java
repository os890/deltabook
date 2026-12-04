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

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.assertj.core.api.AbstractAssert;

import org.os890.deltabook.cdi.ChangeReport;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.excel.ReportKind;

/** Assertions of a {@link ChangeReport}. */
public class ChangeReportAssert extends AbstractAssert<ChangeReportAssert, ChangeReport> {

    public ChangeReportAssert(ChangeReport actual) {
        super(actual, ChangeReportAssert.class);
    }

    /** The report has the name. */
    public ChangeReportAssert hasName(String name) {
        isNotNull();
        if (!actual.name().equals(name)) {
            failWithMessage("Expected the change report to be named <%s> but was <%s>", name, actual.name());
        }
        return this;
    }

    /** The transaction was committed. */
    public ChangeReportAssert isCommitted() {
        isNotNull();
        if (!actual.isCommitted()) {
            failWithMessage("Expected the change report <%s> to be committed but it was %s",
                    actual.name(), actual.outcome());
        }
        return this;
    }

    /** A full report: every entry of the database as added. */
    public ChangeReportAssert isFull() {
        isNotNull();
        if (!actual.isFull()) {
            failWithMessage("Expected <%s> to be a full report but it is the report of a capture", actual.name());
        }
        return this;
    }

    /** The transaction was rolled back. */
    public ChangeReportAssert isRolledBack() {
        isNotNull();
        if (actual.outcome() != ChangeReport.Outcome.ROLLED_BACK) {
            failWithMessage("Expected the change report <%s> to be rolled back but it was %s",
                    actual.name(), actual.outcome());
        }
        return this;
    }

    /** Exactly these kinds of reports have entries. */
    public ChangeReportAssert hasKinds(ReportKind... kinds) {
        isNotNull();
        Set<ReportKind> expected = kinds.length == 0 ? Set.of() : Set.copyOf(Arrays.asList(kinds));
        if (!actual.kinds().equals(expected)) {
            failWithMessage("Expected the change report <%s> to have the reports %s but it has %s",
                    actual.name(), sorted(expected), actual.kinds());
        }
        return this;
    }

    /** No report has entries: nothing changed (or a rollback) and no errors. */
    public ChangeReportAssert hasNoReports() {
        return hasKinds();
    }

    /** Exactly these error messages, in the order they were added. */
    public ChangeReportAssert hasErrors(String... messages) {
        isNotNull();
        List<String> actualMessages = actual.errors().stream().map(ReportError::message).toList();
        if (!actualMessages.equals(List.of(messages))) {
            failWithMessage("Expected the change report <%s> to have the errors%n  %s%nbut it has%n  %s",
                    actual.name(), List.of(messages), actualMessages);
        }
        return this;
    }

    /** No errors were added. */
    public ChangeReportAssert hasNoErrors() {
        return hasErrors();
    }

    /** The diff of the report (it has to have one: a committed, closed capture). */
    public SnapshotDiffAssert diff() {
        isNotNull();
        if (actual.diff().isEmpty()) {
            failWithMessage("Expected the change report <%s> to have a diff but it has none (%s, %s)",
                    actual.name(), actual.outcome(), actual.isClosed() ? "closed" : "not closed");
        }
        return new SnapshotDiffAssert(actual.diff().orElseThrow());
    }

    /** The diff of the entities the filter includes (the report has to have a diff). */
    public SnapshotDiffAssert diff(EntityFilter filter) {
        diff();
        return new SnapshotDiffAssert(actual.diff(filter).orElseThrow());
    }

    private static List<ReportKind> sorted(Set<ReportKind> kinds) {
        return kinds.stream().sorted().toList();
    }
}
