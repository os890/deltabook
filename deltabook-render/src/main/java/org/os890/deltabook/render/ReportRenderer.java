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
import java.util.List;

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
}
