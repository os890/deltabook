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

/**
 * Keeps snapshots (memory, files, a database, …). Implementations are stateless or thread-safe: one instance serves
 * every capture; registered with the {@link java.util.ServiceLoader} (a public class with a public no-argument
 * constructor) or, with the CDI integration, as a CDI bean.
 */
public interface SnapshotStore {

    /** The name the configuration entry {@value StoreSettings#STORE} chooses the store by (e.g. {@code memory}). */
    String name();

    /**
     * Starts a snapshot: its tables are written one after the other, then the writer is {@linkplain
     * SnapshotWriter#finish() finished} (or {@linkplain SnapshotWriter#abort() aborted} after a failure).
     *
     * @param settings the configuration (e.g. a directory or a data source name of the store)
     */
    SnapshotWriter begin(StoreSettings settings);
}
