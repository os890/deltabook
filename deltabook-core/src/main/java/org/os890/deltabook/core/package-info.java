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
 * Snapshots of the {@link org.os890.deltabook.api.Reported} entities and their diff.
 *
 * <ul>
 *   <li>{@link org.os890.deltabook.core.SnapshotModel}: the tables and columns, derived once from the JPA metamodel.
 *   <li>{@link org.os890.deltabook.core.Snapshots}: reads a {@link org.os890.deltabook.core.Snapshot} inside the
 *       caller's transaction (JPA projection queries), optionally filtered by a {@link
 *       org.os890.deltabook.core.SnapshotFilter}.
 *   <li>{@link org.os890.deltabook.core.SnapshotDiff}: added, updated and removed entries per entity.
 *   <li>{@link org.os890.deltabook.core.ReportError}: an error the business code reports.
 *   <li>{@link org.os890.deltabook.core.spi.SnapshotStore}: where a snapshot is kept (the storage SPI; in memory or in
 *       JSON files built in), read as a {@link org.os890.deltabook.core.SnapshotSource}.
 * </ul>
 *
 * <p>Every value of a snapshot is its text by the attribute's {@link org.os890.deltabook.api.ReportConverter} (by
 * default {@link org.os890.deltabook.api.DefaultReportConverter}), so a snapshot holds no entity after it was taken.
 */
package org.os890.deltabook.core;
