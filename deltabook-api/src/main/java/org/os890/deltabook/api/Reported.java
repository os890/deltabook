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
 * Marks a JPA entity whose entries are part of every snapshot, and so of the added, updated and removed reports.
 *
 * <p>The columns of the entity are its singular persistent attributes in declaration order (super classes first): basic
 * attributes, embedded attributes (flattened to {@code embedded.attribute}) and to-one references (the referenced
 * entry's key). The key columns come first; {@code @Version} attributes, collections and attributes with {@link
 * NotReported} are no columns.
 *
 * <p>A subclass of a reported entity is part of the super class's table unless it is annotated itself.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Reported {

    /** The entity's name in the reports (the sheet name); empty means the JPA entity name. */
    String name() default "";

    /** The position of the entity's sheet: ascending, then by name. */
    int order() default 0;
}
