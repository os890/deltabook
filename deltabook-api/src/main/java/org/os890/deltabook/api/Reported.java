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
 * Marks a JPA entity whose entries are part of every snapshot (and so of the added, updated and removed reports), and
 * chooses the {@link ReportConverter} of an attribute.
 *
 * <p><b>On an entity class</b>: the entity is reported. Its columns are its singular persistent attributes in
 * declaration order (super classes first): basic attributes, embedded attributes (flattened to {@code
 * embedded.attribute}) and to-one references (the referenced entry's key). The key columns come first; {@code @Version}
 * attributes, collections and attributes with {@link NotReported} are no columns. A subclass of a reported entity is
 * part of the super class's table unless it is annotated itself. {@link #converter()} is the converter of every basic
 * attribute of the entity (also inside embedded values) whose type it accepts and that has none of its own; {@link
 * #nullText()} the text of {@code null} in every column of the entity.
 *
 * <p><b>On an attribute</b> (its field or getter): only {@link #converter()} and {@link #nullText()} apply, {@link
 * #name()} and {@link #order()} must stay unset. The converter gets the attribute's value: for a reference the loaded referenced entity,
 * for an embedded attribute the embedded value, which is then one column instead of being flattened. The annotation is
 * only read on the attributes of reported entities (and of the entities they reference by key).
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.FIELD, ElementType.METHOD})
public @interface Reported {

    /** Entity: its name in the reports (the sheet name); empty means the JPA entity name. */
    String name() default "";

    /** Entity: the position of its sheet, ascending, then by name. */
    int order() default 0;

    /**
     * Entity: the converter of its basic attributes it accepts; attribute: the attribute's converter. {@link
     * DefaultReportConverter} means none.
     */
    Class<? extends ReportConverter<?>> converter() default DefaultReportConverter.class;

    /**
     * The text of {@code null}: entity: in all its columns; attribute: in its column(s), instead of the entity's (an
     * attribute that sets the default {@value DefaultReportConverter#NULL} keeps the entity's). Also the text of a
     * missing reference or embedded value, and of a {@code null} result of a converter.
     */
    String nullText() default DefaultReportConverter.NULL;
}
