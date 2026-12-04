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
package org.os890.deltabook.core.store;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import org.os890.deltabook.core.SnapshotSource;

/**
 * A snapshot stored in a directory of JSON files, one per table; closing it deletes the directory.
 *
 * @param directory the snapshot's own directory
 * @param tables one table per reported entity (that the filter did not skip), in the model's order
 */
public record JsonFileSnapshot(Path directory, List<JsonFileTable> tables) implements SnapshotSource {

    public JsonFileSnapshot {
        tables = List.copyOf(tables);
    }

    /** Deletes the snapshot's directory with its files (again: nothing). */
    @Override
    public void close() {
        delete(directory);
    }

    static void delete(Path directory) {
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
