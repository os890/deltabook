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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.SnapshotSource;

/** The {@link ReportContribution}s of the {@link ServiceLoader}, and their content for a report. */
public final class ReportContributions {

    private ReportContributions() {}

    /** Every contribution of the {@link ServiceLoader} (of the context class loader and deltabook's), one per class. */
    public static List<ReportContribution> available() {
        Map<Class<?>, ReportContribution> contributions = new LinkedHashMap<>();
        List<ClassLoader> loaders = new ArrayList<>();
        if (Thread.currentThread().getContextClassLoader() != null) {
            loaders.add(Thread.currentThread().getContextClassLoader());
        }
        loaders.add(ReportContributions.class.getClassLoader());
        for (ClassLoader loader : loaders) {
            for (ServiceLoader.Provider<ReportContribution> provider :
                    ServiceLoader.load(ReportContribution.class, loader).stream().toList()) {
                try {
                    contributions.putIfAbsent(provider.type(), provider.get());
                } catch (java.util.ServiceConfigurationError | LinkageError unavailable) {
                    // a contribution whose library is missing: the reports stay usable
                }
            }
        }
        return List.copyOf(contributions.values());
    }

    /** The sheets every contribution puts in front of the report of the kind. */
    public static List<ReportSheet> leadingSheets(ReportKind kind, ReportContent report) {
        List<ReportSheet> sheets = new ArrayList<>();
        available().forEach(contribution -> sheets.addAll(contribution.leadingSheets(kind, report)));
        return sheets;
    }

    /** The reports of every contribution for the report. */
    public static List<ExtraReport> reports(ReportContent report) {
        List<ExtraReport> reports = new ArrayList<>();
        available().forEach(contribution -> reports.addAll(contribution.reports(report)));
        return reports;
    }

    /** The sheets every contribution puts in front of a streamed full report. */
    public static List<ReportSheet> leadingSheetsOfFull(String name, SnapshotSource snapshot, EntityFilter filter) {
        List<ReportSheet> sheets = new ArrayList<>();
        available().forEach(contribution -> sheets.addAll(contribution.leadingSheetsOfFull(name, snapshot, filter)));
        return sheets;
    }

    /** The reports of every contribution for a streamed full report. */
    public static List<ExtraReport> reportsOfFull(String name, SnapshotSource snapshot, EntityFilter filter) {
        List<ExtraReport> reports = new ArrayList<>();
        available().forEach(contribution -> reports.addAll(contribution.reportsOfFull(name, snapshot, filter)));
        return reports;
    }
}
