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
package org.os890.deltabook.core;

import java.util.List;

/**
 * A snapshot whose tables can be read in key order: in memory ({@link Snapshot}) or stored in files ({@link
 * StoredSnapshot}). {@link SnapshotDiff#of} merges two of them, so a stored snapshot is never loaded as a whole.
 */
public interface SnapshotSource extends AutoCloseable {

    /** One table per reported entity (that the filter did not skip), in the model's order. */
    List<? extends TableSource> tables();

    /** The number of entries of all tables. */
    default int size() {
        return tables().stream().mapToInt(TableSource::size).sum();
    }

    /** Releases what the snapshot holds (a stored snapshot deletes its files); nothing for one in memory. */
    @Override
    default void close() {}
}
