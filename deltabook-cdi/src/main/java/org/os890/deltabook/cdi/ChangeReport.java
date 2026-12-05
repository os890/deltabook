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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.os890.deltabook.core.ColumnTags;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.render.ReportContent;
import org.os890.deltabook.render.ReportRenderer;
import org.os890.deltabook.render.ReportRenderers;

/**
 * The CDI event fired after the transaction of a {@link ChangeCapture} completed (synchronously, in the thread that
 * completed it): on a commit with the diff and the errors, on a rollback with the errors only. The files are written
 * on demand, in the formats of the format modules on the class path ({@code deltabook-excel}, {@code -json}, {@code
 * -markdown}); {@link #content()} is the input of each format's own API, e.g. {@code
 * ExcelReports.render(report.content())} for the workbooks in memory.
 *
 * <p>Every part of a report can be narrowed to entities with an {@link EntityFilter} ({@code diff(filter)}, {@code
 * kinds(filter)}, {@code content(filter)}, {@code writeTo(directory, baseName, filter)}): several reports from one
 * capture. The errors are never filtered.
 *
 * <pre>{@code
 * void write(@Observes ChangeReport report) {
 *     report.writeTo(Path.of("reports"));   // e.g. book-import-added.xlsx, book-import-errors.xlsx
 * }
 * }</pre>
 */
public final class ChangeReport {

    /** The configuration entry of the formats {@link #writeTo(Path, String, EntityFilter)} writes. */
    public static final String FORMATS = "deltabook.report.formats";

    /** How the transaction completed. */
    public enum Outcome {
        COMMITTED,
        ROLLED_BACK
    }

    private final String name;

    private final Outcome outcome;

    private final SnapshotDiff diff;

    private final List<ReportError> errors;

    private final boolean closed;

    private final ColumnTags tags;

    private final boolean full;

    private volatile Iterable<? extends ReportRenderer> renderers = List.of();

    ChangeReport(
            String name,
            Outcome outcome,
            SnapshotDiff diff,
            List<ReportError> errors,
            boolean closed,
            ColumnTags tags) {
        this(name, outcome, diff, errors, closed, tags, false);
    }

    ChangeReport(
            String name,
            Outcome outcome,
            SnapshotDiff diff,
            List<ReportError> errors,
            boolean closed,
            ColumnTags tags,
            boolean full) {
        this.name = name;
        this.outcome = outcome;
        this.diff = diff;
        this.errors = List.copyOf(errors);
        this.closed = closed;
        this.tags = tags;
        this.full = full;
    }

    /**
     * Whether this is a full report ({@link ChangeReporting#fullReport}): every entry of the database as added, not the
     * changes of a business flow.
     */
    public boolean isFull() {
        return full;
    }

    /** The name of the business flow. */
    public String name() {
        return name;
    }

    public Outcome outcome() {
        return outcome;
    }

    public boolean isCommitted() {
        return outcome == Outcome.COMMITTED;
    }

    /** Whether the capture was closed before the transaction completed (otherwise a commit has no diff). */
    public boolean isClosed() {
        return closed;
    }

    /** The diff of a committed, closed capture; empty after a rollback. */
    public Optional<SnapshotDiff> diff() {
        return Optional.ofNullable(diff);
    }

    /** The errors the business code added. */
    public List<ReportError> errors() {
        return errors;
    }

    /** The diff of the entities the filter includes; empty after a rollback. */
    public Optional<SnapshotDiff> diff(EntityFilter filter) {
        return diff().map(all -> all.filter(filter));
    }

    /** The kinds of reports that have entries, in kind order. */
    public Set<ReportKind> kinds() {
        return kinds(EntityFilter.ALL);
    }

    /** The kinds of reports that have entries for the entities the filter includes (errors: always), in kind order. */
    public Set<ReportKind> kinds(EntityFilter filter) {
        SnapshotDiff part = diff(filter).orElse(null);
        Set<ReportKind> kinds = EnumSet.noneOf(ReportKind.class);
        for (ReportKind kind : ReportKind.values()) {
            if (kind.hasContent(part, errors)) {
                kinds.add(kind);
            }
        }
        return kinds;
    }

    /** True when there is no report: nothing changed (or a rollback) and no errors. */
    public boolean isEmpty() {
        return kinds().isEmpty();
    }

    /**
     * What the formats render: name, outcome, whether it is a full report, the diff (or none), the errors and the
     * column tags; e.g. {@code ExcelReports.render(report.content())} or {@code MarkdownReports.render(...)}.
     */
    public ReportContent content() {
        return content(EntityFilter.ALL);
    }

    /** {@link #content()} of the entities the filter includes (the errors unfiltered). */
    public ReportContent content(EntityFilter filter) {
        return new ReportContent(name, outcome.name(), full, diff(filter).orElse(null), errors, tags);
    }

    /**
     * Writes every report that has entries to the directory (created if missing) in the configured formats (default
     * {@code excel}: {@code <name>-<kind>.xlsx}), replacing files of the same name; the name is made a safe file name.
     *
     * @return the written files, in the order of the formats
     */
    public List<Path> writeTo(Path directory) {
        return writeTo(directory, fileName(name));
    }

    /** Like {@link #writeTo(Path)}, with the files named after the base name ({@code <baseName>-<kind>.xlsx}, …). */
    public List<Path> writeTo(Path directory, String baseName) {
        return writeTo(directory, baseName, EntityFilter.ALL);
    }

    /**
     * Writes the reports of the entities the filter includes (and the errors) that have entries, in the formats of the
     * configuration entry {@value #FORMATS} (default: {@code excel}): e.g. one set of files per team from one capture.
     */
    public List<Path> writeTo(Path directory, String baseName, EntityFilter filter) {
        return writeTo(directory, baseName, filter, configuredFormats());
    }

    /** The formats of the configuration entry {@value #FORMATS}, default {@code excel}. */
    static String[] configuredFormats() {
        String formats = DeltabookConfig.value(FORMATS).orElse(ReportRenderers.DEFAULT);
        return Arrays.stream(formats.split(","))
                .map(String::trim)
                .filter(format -> !format.isEmpty())
                .toArray(String[]::new);
    }

    /**
     * Writes the reports of the entities the filter includes (and the errors) in the given formats: {@code excel}
     * ({@code <baseName>-<kind>.xlsx}), {@code json} ({@code <baseName>.json}), {@code markdown} ({@code
     * <baseName>-<kind>.md}), {@code summary} ({@code <baseName>.md}) or a custom renderer's.
     *
     * @return the written files, in the order of the formats
     * @throws IllegalArgumentException for an unknown format
     */
    public List<Path> writeTo(Path directory, String baseName, EntityFilter filter, String... formats) {
        ReportContent content = content(filter);
        List<Path> files = new ArrayList<>();
        for (String format : formats) {
            files.addAll(ReportRenderers.named(format, renderers).write(content, directory, fileName(baseName)));
        }
        return files;
    }

    /** The renderers of the CDI container (besides the {@code ServiceLoader}'s); set by {@link ChangeReporting}. */
    ChangeReport rendering(Iterable<? extends ReportRenderer> renderers) {
        this.renderers = renderers;
        return this;
    }

    @Override
    public String toString() {
        return "ChangeReport[" + name + ", " + (full ? "full" : outcome) + ", " + kinds() + ", " + errors.size()
                + " errors]";
    }

    static String fileName(String name) {
        String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
        return safe.isEmpty() ? "report" : safe;
    }
}
