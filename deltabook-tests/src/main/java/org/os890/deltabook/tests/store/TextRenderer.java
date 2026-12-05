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
package org.os890.deltabook.tests.store;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import jakarta.enterprise.context.ApplicationScoped;

import org.os890.deltabook.render.ReportContent;
import org.os890.deltabook.render.ReportRenderer;

/** A custom format as a CDI bean ({@value #NAME}): the diff as text, {@code <base>.txt}. */
@ApplicationScoped
public class TextRenderer implements ReportRenderer {

    public static final String NAME = "text";

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public List<Path> write(ReportContent report, Path directory, String baseName) {
        if (report.diff() == null) {
            return List.of();
        }
        try {
            Files.createDirectories(directory);
            return List.of(Files.writeString(directory.resolve(baseName + ".txt"), report.diff().toText()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
