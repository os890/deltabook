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
package org.os890.deltabook.markdown;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.render.ReportContent;
import org.os890.deltabook.render.ReportRenderer;

/**
 * A short Markdown summary ({@value #NAME}, {@code <base>.md}), e.g. for a chat or a pull request: a heading, a line
 * of the outcome and the counts, the diff as text ({@link SnapshotDiff#toText()}) and a table of the errors. The
 * reports themselves as Markdown: {@link MarkdownRenderer}.
 */
public class SummaryRenderer implements ReportRenderer {

    /** The format's name. */
    public static final String NAME = "summary";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Path> write(ReportContent report, Path directory, String baseName) {
        if (!report.hasContent()) {
            return List.of();
        }
        String text = text(report);
        return List.of(ReportRenderer.writeFile(directory, baseName + ".md", out -> {
            try {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }));
    }

    /** The Markdown text of the report. */
    static String text(ReportContent report) {
        StringBuilder text = new StringBuilder("# ").append(report.name()).append("\n\n");
        List<String> summary = new ArrayList<>();
        summary.add(report.full() ? "full report" : report.outcome().toLowerCase(Locale.ROOT).replace('_', ' '));
        if (report.diff() != null) {
            int added = report.diff().counts().stream().mapToInt(SnapshotDiff.Counts::added).sum();
            int updated = report.diff().counts().stream().mapToInt(SnapshotDiff.Counts::updated).sum();
            int removed = report.diff().counts().stream().mapToInt(SnapshotDiff.Counts::removed).sum();
            summary.add(added + " added, " + updated + " updated, " + removed + " removed");
        }
        summary.add(report.errors().size() + (report.errors().size() == 1 ? " error" : " errors"));
        text.append(String.join(" · ", summary)).append('\n');
        if (report.diff() != null && !report.diff().isEmpty()) {
            text.append("\n```text\n").append(report.diff().toText()).append("\n```\n");
        }
        if (!report.errors().isEmpty()) {
            text.append("\n## Errors\n\n| entity | key | field | message | details |\n|---|---|---|---|---|\n");
            for (ReportError error : report.errors()) {
                String details = error.details().entrySet().stream()
                        .map(detail -> detail.getKey() + "=" + detail.getValue())
                        .collect(Collectors.joining(", "));
                text.append("| ").append(cell(error.entity()))
                        .append(" | ").append(cell(error.key()))
                        .append(" | ").append(cell(error.field()))
                        .append(" | ").append(cell(error.message()))
                        .append(" | ").append(cell(details))
                        .append(" |\n");
            }
        }
        return text.toString();
    }

    private static String cell(String value) {
        return value == null ? "" : MarkdownReports.cell(value);
    }
}
