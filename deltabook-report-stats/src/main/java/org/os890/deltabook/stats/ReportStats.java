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
package org.os890.deltabook.stats;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import org.os890.deltabook.core.EntityDiff;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.ReportKind;
import org.os890.deltabook.core.SnapshotSource;
import org.os890.deltabook.core.TableSource;
import org.os890.deltabook.core.UpdatedRow;
import org.os890.deltabook.render.ExtraReport;
import org.os890.deltabook.render.ReportContent;
import org.os890.deltabook.render.ReportContribution;
import org.os890.deltabook.render.ReportSheet;
import org.os890.deltabook.render.ReportTable;

/**
 * The statistics of the reports, registered with the {@link java.util.ServiceLoader}.
 *
 * <ul>
 *   <li>A sheet {@value #SUMMARY} in front of every report: the report (name, kind, outcome, when it was written, its
 *       entity sheets and entries), then per entity its entries and their share; in the updated report also the
 *       changed cells and the most changed columns. In the errors report: the errors per entity, per field and per
 *       message.
 *   <li>A report {@value #OVERVIEW} ({@code <base>-overview.xlsx}, {@code .md}): the report, per entity its entries
 *       before and after and its added, updated and removed entries, and the reports with their entries.
 * </ul>
 */
public class ReportStats implements ReportContribution {

    /** The name of the sheet in front of every report. */
    public static final String SUMMARY = "summary";

    /** The id of the overview report. */
    public static final String OVERVIEW = "overview";

    /** The columns listed as the most changed ones of an entity. */
    static final int MOST_CHANGED = 3;

    private static final List<String> OVERVIEW_COLUMNS =
            List.of("report", "outcome", "written at", "entities", "changes", "errors");

    private static final DateTimeFormatter WRITTEN_AT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final Clock clock;

    public ReportStats() {
        this(Clock.systemDefaultZone());
    }

    ReportStats(Clock clock) {
        this.clock = clock;
    }

    @Override
    public List<ReportSheet> leadingSheets(ReportKind kind, ReportContent report) {
        if (kind == ReportKind.ERRORS) {
            return List.of(new ReportSheet(SUMMARY, errorsSummary(report)));
        }
        Function<EntityDiff, Integer> entries = entriesOf(kind);
        List<EntityDiff> entities = report.diff().entities().stream()
                .filter(entity -> entries.apply(entity) > 0)
                .toList();
        int total = entities.stream().mapToInt(entries::apply).sum();
        List<ReportTable> tables = new ArrayList<>();
        tables.add(reportTable(report.name(), kind, outcome(report), entities.size(), total));
        boolean updated = kind == ReportKind.UPDATED;
        List<String> columns = new ArrayList<>(List.of("entity", "entries", "share"));
        if (updated) {
            columns.addAll(List.of("changed cells", "most changed columns"));
        }
        List<List<String>> rows = new ArrayList<>();
        int changedCells = 0;
        for (EntityDiff entity : entities) {
            int count = entries.apply(entity);
            List<String> row = new ArrayList<>(List.of(entity.entity(), Integer.toString(count), share(count, total)));
            if (updated) {
                int cells = entity.updated().stream().mapToInt(changed -> changed.changedColumns().size()).sum();
                changedCells += cells;
                row.addAll(List.of(Integer.toString(cells), mostChanged(entity)));
            }
            rows.add(row);
        }
        List<String> totals = new ArrayList<>(List.of("total", Integer.toString(total), share(total, total)));
        if (updated) {
            totals.addAll(List.of(Integer.toString(changedCells), ""));
        }
        rows.add(totals);
        tables.add(new ReportTable("entities", columns, rows));
        return List.of(new ReportSheet(SUMMARY, tables));
    }

    @Override
    public List<ExtraReport> reports(ReportContent report) {
        if (!report.hasContent()) {
            return List.of();
        }
        List<ReportTable> tables = new ArrayList<>();
        int changes = 0;
        List<List<String>> rows = new ArrayList<>();
        if (report.diff() != null) {
            int before = 0;
            int after = 0;
            int added = 0;
            int updated = 0;
            int removed = 0;
            for (EntityDiff entity : report.diff().entities()) {
                int entityChanges = entity.added().size() + entity.updated().size() + entity.removed().size();
                rows.add(List.of(entity.entity(), Integer.toString(entity.entriesBefore()),
                        Integer.toString(entity.entriesAfter()), Integer.toString(entity.added().size()),
                        Integer.toString(entity.updated().size()), Integer.toString(entity.removed().size()),
                        Integer.toString(entityChanges)));
                before += entity.entriesBefore();
                after += entity.entriesAfter();
                added += entity.added().size();
                updated += entity.updated().size();
                removed += entity.removed().size();
                changes += entityChanges;
            }
            rows.add(List.of("total", Integer.toString(before), Integer.toString(after), Integer.toString(added),
                    Integer.toString(updated), Integer.toString(removed), Integer.toString(changes)));
        }
        tables.add(new ReportTable("report", OVERVIEW_COLUMNS, List.of(List.of(report.name(), outcome(report),
                writtenAt(), Integer.toString(report.diff() == null ? 0 : report.diff().entities().size()),
                Integer.toString(changes), Integer.toString(report.errors().size())))));
        if (report.diff() != null) {
            tables.add(new ReportTable("entities", List.of("entity", "entries before", "entries after", "added",
                    "updated", "removed", "changes"), rows));
        }
        List<List<String>> reports = new ArrayList<>();
        for (ReportKind kind : ReportKind.values()) {
            if (kind.hasContent(report.diff(), report.errors())) {
                int entries = kind == ReportKind.ERRORS
                        ? report.errors().size()
                        : report.diff().entities().stream().mapToInt(entity -> entriesOf(kind).apply(entity)).sum();
                reports.add(List.of(kind.id(), Integer.toString(entries)));
            }
        }
        tables.add(new ReportTable("reports", List.of("report", "entries"), reports));
        return List.of(new ExtraReport(OVERVIEW, List.of(new ReportSheet(OVERVIEW, tables))));
    }

    @Override
    public List<ReportSheet> leadingSheetsOfFull(String name, SnapshotSource snapshot, EntityFilter filter) {
        List<? extends TableSource> tables = withEntries(snapshot, filter);
        int total = tables.stream().mapToInt(TableSource::size).sum();
        List<List<String>> rows = new ArrayList<>();
        tables.forEach(table -> rows.add(List.of(
                table.entity(), Integer.toString(table.size()), share(table.size(), total))));
        rows.add(List.of("total", Integer.toString(total), share(total, total)));
        return List.of(new ReportSheet(SUMMARY, List.of(
                reportTable(name, ReportKind.ADDED, "full report", tables.size(), total),
                new ReportTable("entities", List.of("entity", "entries", "share"), rows))));
    }

    @Override
    public List<ExtraReport> reportsOfFull(String name, SnapshotSource snapshot, EntityFilter filter) {
        List<? extends TableSource> tables = withEntries(snapshot, filter);
        if (tables.isEmpty()) {
            return List.of();
        }
        int total = tables.stream().mapToInt(TableSource::size).sum();
        List<List<String>> rows = new ArrayList<>();
        tables.forEach(table -> {
            String size = Integer.toString(table.size());
            rows.add(List.of(table.entity(), "0", size, size, "0", "0", size));
        });
        String all = Integer.toString(total);
        rows.add(List.of("total", "0", all, all, "0", "0", all));
        return List.of(new ExtraReport(OVERVIEW, List.of(new ReportSheet(OVERVIEW, List.of(
                new ReportTable("report", OVERVIEW_COLUMNS, List.of(List.of(
                        name, "full report", writtenAt(), Integer.toString(tables.size()), all, "0"))),
                new ReportTable("entities", List.of("entity", "entries before", "entries after", "added",
                        "updated", "removed", "changes"), rows),
                new ReportTable("reports", List.of("report", "entries"),
                        List.of(List.of(ReportKind.ADDED.id(), all))))))));
    }

    /** The summary of the errors report: the report, then the errors per entity, per field and per message. */
    private List<ReportTable> errorsSummary(ReportContent report) {
        List<ReportError> errors = report.errors();
        return List.of(
                reportTable(report.name(), ReportKind.ERRORS, outcome(report), 1, errors.size()),
                counted("errors per entity", List.of("entity"), errors,
                        error -> List.of(orEmpty(error.entity()))),
                counted("errors per field", List.of("entity", "field"), errors,
                        error -> List.of(orEmpty(error.entity()), orEmpty(error.field()))),
                counted("errors per message", List.of("message"), errors, error -> List.of(error.message())));
    }

    /** The errors counted by the group, most first, then in the order first seen. */
    private static ReportTable counted(
            String title, List<String> columns, List<ReportError> errors, Function<ReportError, List<String>> group) {
        Map<List<String>, Integer> counts = new LinkedHashMap<>();
        errors.forEach(error -> counts.merge(group.apply(error), 1, Integer::sum));
        List<String> header = new ArrayList<>(columns);
        header.add("errors");
        List<List<String>> rows = new ArrayList<>();
        counts.entrySet().stream()
                .sorted(Map.Entry.<List<String>, Integer>comparingByValue().reversed())
                .forEach(count -> {
                    List<String> row = new ArrayList<>(count.getKey());
                    row.add(Integer.toString(count.getValue()));
                    rows.add(row);
                });
        return new ReportTable(title, header, rows);
    }

    private ReportTable reportTable(String name, ReportKind kind, String outcome, int sheets, int entries) {
        return new ReportTable("report", List.of("report", "kind", "outcome", "written at", "sheets", "entries"),
                List.of(List.of(name, kind.id(), outcome, writtenAt(), Integer.toString(sheets),
                        Integer.toString(entries))));
    }

    /** The columns changed most often in the entity's updated entries, with how often: {@code price (8), …}. */
    private static String mostChanged(EntityDiff entity) {
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (UpdatedRow row : entity.updated()) {
            row.changedColumns().forEach(column -> counts.merge(column, 1, Integer::sum));
        }
        return counts.entrySet().stream()
                .sorted(Map.Entry.<Integer, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey(Comparator.naturalOrder())))
                .limit(MOST_CHANGED)
                .map(count -> entity.columns().get(count.getKey()).name() + " (" + count.getValue() + ")")
                .reduce((left, right) -> left + ", " + right)
                .orElse("");
    }

    private static Function<EntityDiff, Integer> entriesOf(ReportKind kind) {
        return switch (kind) {
            case ADDED -> entity -> entity.added().size();
            case UPDATED -> entity -> entity.updated().size();
            case REMOVED -> entity -> entity.removed().size();
            case ERRORS -> entity -> 0;
        };
    }

    private static List<? extends TableSource> withEntries(SnapshotSource snapshot, EntityFilter filter) {
        return snapshot.tables().stream()
                .filter(table -> filter.includes(table.entity()) && table.size() > 0)
                .toList();
    }

    private static String outcome(ReportContent report) {
        return report.full() ? "full report" : report.outcome().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    /** The share in whole percent, e.g. {@code 75 %}. */
    static String share(int part, int total) {
        return total == 0 ? "0 %" : Math.round(part * 100.0 / total) + " %";
    }

    private String writtenAt() {
        return LocalDateTime.now(clock).format(WRITTEN_AT);
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }
}
