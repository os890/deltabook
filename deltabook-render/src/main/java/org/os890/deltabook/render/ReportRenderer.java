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

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;

import org.os890.deltabook.core.ColumnTags;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.core.SnapshotSource;

/**
 * Writes reports in one format. Implementations are stateless or thread-safe: one instance serves every report;
 * registered with the {@link java.util.ServiceLoader} (a public class with a public no-argument constructor) or, with
 * the CDI integration, as a CDI bean. The configuration entry {@code deltabook.report.formats} names the renderers
 * {@code ChangeReport.writeTo} uses.
 */
public interface ReportRenderer {

    /** The name of the format (e.g. {@code json}). */
    String name();

    /**
     * Writes the report as files of the format into the directory (created if missing), named after the base name;
     * none when the report has nothing to report.
     *
     * @return the written files
     * @throws java.io.UncheckedIOException when a file cannot be written
     */
    List<Path> write(ReportContent report, Path directory, String baseName);

    /**
     * Writes the full report of a snapshot (every entry of the entities the filter includes, as added; outcome {@code
     * COMMITTED}, no errors), none when it has no entries. By default from the diff against an empty snapshot, built in
     * memory; a format that can streams it from the snapshot's tables instead ({@code excel}, {@code markdown}).
     *
     * @param name the report's name
     * @param tags the column tags, or {@code null} for none
     * @return the written files
     * @throws java.io.UncheckedIOException when a file cannot be written
     */
    default List<Path> writeFull(
            String name,
            SnapshotSource snapshot,
            EntityFilter filter,
            ColumnTags tags,
            Path directory,
            String baseName) {
        SnapshotDiff full = SnapshotDiff.full(snapshot, filter);
        return write(new ReportContent(name, "COMMITTED", true, full, List.of(), tags), directory, baseName);
    }

    /**
     * Writes a file of a renderer into the directory (created if missing), replacing one of the same name.
     *
     * @return the file
     * @throws UncheckedIOException when it cannot be written
     */
    static Path writeFile(Path directory, String fileName, Consumer<OutputStream> content) {
        try {
            Files.createDirectories(directory);
            Path file = directory.resolve(fileName);
            try (OutputStream out = Files.newOutputStream(file)) {
                content.accept(out);
            }
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
