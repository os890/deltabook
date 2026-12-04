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

import org.os890.deltabook.core.Key;
import org.os890.deltabook.core.Row;
import org.os890.deltabook.core.TableSource;

/** Writes the entries of one table, in any order. */
public interface TableWriter {

    /** Adds an entry (its key and its texts, one per column). */
    void add(Row row);

    /** The table, readable in key order ({@link Key#compareTo}). */
    TableSource finish();

    /** The error of two entries with the same key, for a store that detects it while writing. */
    static IllegalStateException duplicateKey(String entity, Key key) {
        return new IllegalStateException(entity + ": two entries with the key " + key);
    }
}
