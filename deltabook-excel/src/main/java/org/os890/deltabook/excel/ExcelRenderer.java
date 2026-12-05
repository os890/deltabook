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
package org.os890.deltabook.excel;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.os890.deltabook.core.ColumnTags;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.SnapshotSource;
import org.os890.deltabook.render.ExtraReport;
import org.os890.deltabook.render.ReportContent;
import org.os890.deltabook.render.ReportContributions;
import org.os890.deltabook.render.ReportRenderer;

/** The workbooks ({@value #NAME}): {@code <base>-added.xlsx}, {@code -updated}, {@code -removed}, {@code -errors}. */
public class ExcelRenderer implements ReportRenderer {

    /** The format's name. */
    public static final String NAME = "excel";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Path> write(ReportContent report, Path directory, String baseName) {
        List<Path> files = new ArrayList<>();
        for (ReportKind kind : ReportKind.values()) {
            if (kind.hasContent(report.diff(), report.errors())) {
                files.add(ReportRenderer.writeFile(directory, baseName + "-" + kind.id() + ".xlsx", out ->
                        ExcelReports.write(kind, report, out)));
            }
        }
        if (report.hasContent()) {
            files.addAll(extra(ReportContributions.reports(report), directory, baseName));
        }
        return files;
    }

    /** Streamed from the snapshot's tables ({@link ExcelReports#writeFull}): memory stays low. */
    @Override
    public List<Path> writeFull(
            String name,
            SnapshotSource snapshot,
            EntityFilter filter,
            ColumnTags tags,
            Path directory,
            String baseName) {
        if (!ExcelReports.hasEntries(snapshot, filter)) {
            return List.of();
        }
        List<Path> files = new ArrayList<>();
        files.add(ReportRenderer.writeFile(directory, baseName + "-" + ReportKind.ADDED.id() + ".xlsx", out ->
                ExcelReports.writeFull(name, snapshot, filter, tags, out)));
        files.addAll(extra(ReportContributions.reportsOfFull(name, snapshot, filter), directory, baseName));
        return files;
    }

    /** The workbooks of the reports the contributions add: {@code <base>-<id>.xlsx}. */
    private static List<Path> extra(List<ExtraReport> reports, Path directory, String baseName) {
        List<Path> files = new ArrayList<>();
        for (ExtraReport report : reports) {
            files.add(ReportRenderer.writeFile(directory, baseName + "-" + report.id() + ".xlsx", out ->
                    ExcelReports.write(report, out)));
        }
        return files;
    }
}
