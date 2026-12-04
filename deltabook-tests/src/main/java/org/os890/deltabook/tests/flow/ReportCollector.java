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
package org.os890.deltabook.tests.flow;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.os890.deltabook.cdi.ChangeReport;

/** Observes every change report; can be told to fail (an observer's failure must not undo the commit). */
@ApplicationScoped
public class ReportCollector {

    private final List<ChangeReport> reports = new CopyOnWriteArrayList<>();

    private volatile boolean failing;

    void collect(@Observes ChangeReport report) {
        reports.add(report);
        if (failing) {
            throw new IllegalStateException("the observer fails on purpose");
        }
    }

    public List<ChangeReport> reports() {
        return List.copyOf(reports);
    }

    public int count() {
        return reports.size();
    }

    public void clear() {
        reports.clear();
    }

    public void failing(boolean failing) {
        this.failing = failing;
    }
}
