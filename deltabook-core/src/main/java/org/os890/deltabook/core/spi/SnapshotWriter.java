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
package org.os890.deltabook.core.spi;

import java.util.List;

import org.os890.deltabook.core.Column;
import org.os890.deltabook.core.SnapshotSource;

/** Writes one snapshot, table by table. */
public interface SnapshotWriter {

    /**
     * Starts the next table (after the previous one was finished).
     *
     * @param entity the entity's report name
     * @param columns the columns, the key columns first (the key of a row is the values of its key columns)
     */
    TableWriter table(String entity, List<Column> columns);

    /**
     * The snapshot of the finished tables, in the order they were written; {@linkplain SnapshotSource#close() closing}
     * it releases what the store holds for it.
     */
    SnapshotSource finish();

    /** Releases everything written so far, after a failure. */
    void abort();
}
