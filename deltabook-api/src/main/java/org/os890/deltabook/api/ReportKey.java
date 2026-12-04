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
package org.os890.deltabook.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks the attributes that identify an entry in the reports (a business key), instead of its {@code @Id}: an entry
 * deleted and inserted again with the same business key is then an updated entry, not a removed and an added one.
 *
 * <p>Several attributes form a composite key in declaration order. A key attribute may be a basic attribute or a to-one
 * reference (the referenced entry's key). When an entity has a {@code @ReportKey}, its {@code @Id} is no column (a
 * generated id would differ for the same business entry); annotate it as well to keep it as a key column.
 *
 * <p>The annotation is read on the attribute's field or getter.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD})
public @interface ReportKey {}
