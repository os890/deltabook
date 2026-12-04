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
/**
 * The storage SPI: where a snapshot is kept while a capture runs.
 *
 * <p>A {@link org.os890.deltabook.core.spi.SnapshotStore} has a {@linkplain
 * org.os890.deltabook.core.spi.SnapshotStore#name() name}; the configuration entry {@value
 * org.os890.deltabook.core.spi.StoreSettings#STORE} chooses it ({@code memory} by default). A store is registered with
 * the {@link java.util.ServiceLoader}
 * ({@code META-INF/services/org.os890.deltabook.core.spi.SnapshotStore}) or, with the CDI integration, as a bean of
 * type {@code SnapshotStore}. Built in: {@code memory} ({@link org.os890.deltabook.core.store.MemorySnapshotStore}) and
 * {@code file} ({@link org.os890.deltabook.core.store.JsonFileSnapshotStore}, JSON files sorted by an external sort).
 *
 * <p>A store writes the entries of each table in any order and gives them back in key order ({@link
 * org.os890.deltabook.core.Key#compareTo}): {@link org.os890.deltabook.core.SnapshotDiff#of} merges two snapshots as
 * streams. Two entries with the same key are an error; a store may detect them while writing ({@link
 * org.os890.deltabook.core.spi.TableWriter#duplicateKey}), the diff detects them anyway.
 */
package org.os890.deltabook.core.spi;
