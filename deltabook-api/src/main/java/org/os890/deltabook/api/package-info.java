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
 * The annotations an application puts on its JPA entities and the converter interface; no dependencies, so a domain
 * module can use them without the rest of deltabook.
 *
 * <ul>
 *   <li>{@link org.os890.deltabook.api.Reported} (class): the entity is part of every snapshot; (attribute): its
 *       converter.
 *   <li>{@link org.os890.deltabook.api.ReportKey} (attribute): the entity's key in the reports instead of its
 *       {@code @Id}.
 *   <li>{@link org.os890.deltabook.api.NotReported} (attribute): the attribute is no column of the reports.
 *   <li>{@link org.os890.deltabook.api.ReportConverter} (with {@code @Reported(converter = …)} on an attribute or the
 *       entity): the text of a value; {@link org.os890.deltabook.api.DefaultReportConverter} is the default.
 * </ul>
 */
package org.os890.deltabook.api;
