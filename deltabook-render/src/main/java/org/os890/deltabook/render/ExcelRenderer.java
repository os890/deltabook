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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.os890.deltabook.excel.ExcelReports;
import org.os890.deltabook.excel.ReportKind;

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
            if (ExcelReports.hasContent(kind, report.diff(), report.errors())) {
                files.add(Files.write(directory, baseName + "-" + kind.id() + ".xlsx", out ->
                        ExcelReports.write(kind, report.diff(), report.errors(), report.tags(), out)));
            }
        }
        return files;
    }
}
