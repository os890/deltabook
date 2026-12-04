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
package org.os890.deltabook.demo;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.os890.deltabook.cdi.ChangeReport;

/** Writes the reports of every business flow after its transaction completed. */
@ApplicationScoped
public class ReportFiles {

    private volatile Path directory = Path.of("target", "deltabook-reports");

    private final List<Path> written = new CopyOnWriteArrayList<>();

    void write(@Observes ChangeReport report) {
        List<Path> files = report.writeTo(directory);
        written.addAll(files);
        System.out.printf("%n%s: %s%n", report.name(), report.outcome());
        report.diff().ifPresent(diff -> diff.counts().forEach(counts -> System.out.printf(
                "  %-10s added %d, updated %d, removed %d%n",
                counts.entity(), counts.added(), counts.updated(), counts.removed())));
        report.errors().forEach(error -> System.out.printf(
                "  error: %s %s: %s%n", error.entity(), error.key(), error.message()));
        files.forEach(file -> System.out.println("  -> " + file));
    }

    public void directory(Path directory) {
        this.directory = directory;
    }

    public List<Path> written() {
        return List.copyOf(written);
    }
}
