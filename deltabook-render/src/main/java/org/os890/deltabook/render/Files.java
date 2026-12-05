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
import java.nio.file.Path;
import java.util.function.Consumer;

/** Writes a file of a renderer. */
final class Files {

    private Files() {}

    /** Writes the file into the directory (created if missing), replacing one of the same name. */
    static Path write(Path directory, String fileName, Consumer<OutputStream> content) {
        try {
            java.nio.file.Files.createDirectories(directory);
            Path file = directory.resolve(fileName);
            try (OutputStream out = java.nio.file.Files.newOutputStream(file)) {
                content.accept(out);
            }
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
