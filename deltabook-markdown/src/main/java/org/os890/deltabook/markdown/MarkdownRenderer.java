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

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.os890.deltabook.core.ColumnTags;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.SnapshotSource;
import org.os890.deltabook.render.ReportContent;
import org.os890.deltabook.render.ReportRenderer;

/**
 * The reports as Markdown ({@value #NAME}), one file per workbook and one table per sheet ({@link MarkdownReports}):
 * {@code <base>-added.md}, {@code -updated}, {@code -removed}, {@code -errors}. A short summary instead: {@link
 * SummaryRenderer}.
 */
public class MarkdownRenderer implements ReportRenderer {

    /** The format's name. */
    public static final String NAME = "markdown";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Path> write(ReportContent report, Path directory, String baseName) {
        List<Path> files = new ArrayList<>();
        for (Map.Entry<ReportKind, String> text : MarkdownReports.render(report).entrySet()) {
            byte[] bytes = text.getValue().getBytes(StandardCharsets.UTF_8);
            files.add(ReportRenderer.writeFile(directory, baseName + "-" + text.getKey().id() + ".md", out -> {
                try {
                    out.write(bytes);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }));
        }
        return files;
    }

    /** Streamed from the snapshot's tables ({@link MarkdownReports#writeFull}): memory stays low. */
    @Override
    public List<Path> writeFull(
            String name,
            SnapshotSource snapshot,
            EntityFilter filter,
            ColumnTags tags,
            Path directory,
            String baseName) {
        if (snapshot.tables().stream().noneMatch(table -> filter.includes(table.entity()) && table.size() > 0)) {
            return List.of();
        }
        return List.of(ReportRenderer.writeFile(directory, baseName + "-" + ReportKind.ADDED.id() + ".md", out -> {
            Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
            MarkdownReports.writeFull(name, snapshot, filter, tags, writer);
        }));
    }
}
