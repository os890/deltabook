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
package org.os890.deltabook.cdi;

import java.lang.System.Logger.Level;
import java.util.function.Supplier;
import jakarta.enterprise.event.Event;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;

import org.os890.deltabook.excel.ColumnTags;

/**
 * Fires the report of a capture when its transaction completed (registered with Hibernate's transaction coordinator,
 * so it works for resource-local and JTA transactions alike). An exception of an observer cannot undo the commit; it is
 * logged.
 */
final class CaptureCompletion implements Synchronization {

    private static final System.Logger LOG = System.getLogger(CaptureCompletion.class.getName());

    private final ChangeCapture capture;

    private final Event<ChangeReport> reports;

    private final Supplier<ColumnTags> tags;

    CaptureCompletion(ChangeCapture capture, Event<ChangeReport> reports, Supplier<ColumnTags> tags) {
        this.capture = capture;
        this.reports = reports;
        this.tags = tags;
    }

    @Override
    public void beforeCompletion() {
        // the snapshot after is taken by closing the capture
    }

    @Override
    public void afterCompletion(int status) {
        boolean committed = status == Status.STATUS_COMMITTED;
        ChangeReport report;
        try {
            report = capture.complete(committed, tags.get());
        } catch (RuntimeException e) {
            LOG.log(Level.ERROR, "the change report " + capture.name() + " could not be completed", e);
            return;
        }
        if (committed && !report.isClosed()) {
            LOG.log(
                    Level.WARNING,
                    "the change capture {0} was not closed before the commit: its report has no diff",
                    capture.name());
        }
        try {
            reports.fire(report);
        } catch (RuntimeException e) {
            LOG.log(Level.ERROR, "an observer of the change report " + capture.name() + " failed", e);
        }
    }
}
