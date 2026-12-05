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
 * The format {@code excel}: workbooks (Apache POI, streaming) of the {@link
 * org.os890.deltabook.core.ReportKind#ADDED added}, {@link org.os890.deltabook.core.ReportKind#UPDATED updated} and
 * {@link org.os890.deltabook.core.ReportKind#REMOVED removed} entries of a {@link
 * org.os890.deltabook.core.SnapshotDiff}, and of the {@link org.os890.deltabook.core.ReportKind#ERRORS errors} the
 * business code reported ({@link org.os890.deltabook.excel.ExcelReports}, the renderer {@link
 * org.os890.deltabook.excel.ExcelRenderer}). Every cell is text, so long numbers and canonical values stay exact.
 */
package org.os890.deltabook.excel;
