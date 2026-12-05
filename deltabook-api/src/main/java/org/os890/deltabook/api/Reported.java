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
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares what the reports show: the reported entities, their columns, and columns that other entities add to a
 * sheet for context.
 *
 * <p><b>On an entity class</b> (at most one): the entity is reported, with a sheet of its own. {@link #group()} is the
 * entity's group, a type-safe marker the attributes of other entities name to add columns to its sheet (default: the
 * entity class itself). {@link #name()} and {@link #order()} are the sheet's name and position, {@link #converter()}
 * the converter of every basic attribute of the entity (also inside embedded values) whose type it accepts and that
 * has none of its own, {@link #nullText()} the text of {@code null} in every column of the entity. A subclass of a
 * reported entity is part of the super class's table unless it is annotated itself. {@link #addPrefix()}, {@link
 * #useAsMultiColumn()} and {@link #follow()} are for attributes only.
 *
 * <p><b>On an attribute</b> (its field or getter; repeatable): only an attribute with {@code @Reported} is a column,
 * apart from the key. Every annotation of an attribute is about one sheet: the sheet of its {@link #group()}, by
 * default its own entity's. One without {@link #follow()} makes the attribute a column of that sheet: without a group
 * of its own entity's sheet, with {@code group = X.class} also of the sheet of the entity with the group {@code X},
 * reached along relationships that follow {@code X}. Usually an attribute has one annotation without a group and none
 * or several with one, e.g.
 *
 * <pre>{@code
 * @Reported
 * @Reported(group = Catalog.Books.class, addPrefix = true)
 * String code;
 * }</pre>
 *
 * <p>{@link #name()} is the column's name (default: the attribute's name; in another sheet: the name of the
 * annotation without a group, if it sets one), {@link #order()} its position (scoped to the class: the attributes with
 * an order come first, ascending, then the others in declaration order; the key columns stay in front of the others;
 * in another sheet: among the columns its entity adds there). The converter gets the attribute's value: for a reference
 * the loaded referenced entity, for an embedded attribute the embedded value, which is then one column instead of
 * being flattened. In another sheet, an annotation without a converter or null text uses the ones of the annotation
 * without a group. Basic attributes, embedded values (flattened to {@code embedded.attribute}), to-one references (the
 * referenced entry's key) and collections ({@code [a, b]}) can be columns.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.FIELD, ElementType.METHOD})
@Repeatable(Reported.List.class)
public @interface Reported {

    /**
     * Entity: its name in the reports (the sheet name); empty means the JPA entity name. Attribute: the column's name;
     * empty means the attribute's name.
     */
    String name() default "";

    /**
     * Entity: the position of its sheet, ascending, then by name. Attribute: its position among the columns of its
     * class (0: none, after the ones with an order); unique within the class.
     */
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

    /**
     * Entity: its group, a marker class or interface unique among the reported entities; {@code Void} means the entity
     * class itself. Attribute: the group of the sheet the annotation is about (the attribute is added to it, or, with
     * {@link #follow()}, followed for it); {@code Void} means its own entity's.
     */
    Class<?> group() default Void.class;

    /**
     * Attribute with a {@link #group()}: the column's name in the other sheet starts with the name of the attribute's
     * entity, {@code Genre.code}, e.g. when several entities add a {@code code}.
     */
    boolean addPrefix() default false;

    /**
     * Attribute with a {@link #group()}: when several paths reach the attribute's entity, e.g. a person as a book's
     * author and as its publisher, a column per path instead of one along the shortest; their names start with the
     * entities along each path, {@code Person[author].name} and {@code Person[publisher].name}. Default: one column.
     */
    boolean useAsMultiColumn() default false;

    /**
     * Relationship attribute: {@code true} follows it to the entity it references, for the sheet of the annotation's
     * {@link #group()}, so that entity's attributes with that group are added to the sheet. On the sheet's own entity
     * {@code follow = true} is enough (the group defaults to its own); further along a path, a relationship is followed
     * for a sheet only with {@code follow = true} and the sheet's group, e.g. {@code @Reported(follow = true, group =
     * Catalog.Books.class)} on the genre's shelf for the books' sheet. Repeated for several sheets, one annotation per
     * group. Only in the direction of the attribute, to-one (one value) or to-many (each column the texts of every
     * referenced entry, {@code [a, b]}). When several paths reach an entity, its columns are added once, along the
     * shortest path (of equal ones: the first relationship in declaration order), unless they are {@link
     * #useAsMultiColumn()}. An annotation with {@code follow} only follows and sets nothing but the group; the
     * relationship is a column only with another {@code @Reported}:
     *
     * <pre>{@code
     * @Reported                  // the column "genre": the genre's key
     * @Reported(follow = true)   // followed for its own entity's sheet
     * @ManyToOne Genre genre;
     * }</pre>
     */
    boolean follow() default false;

    /** The container of repeated annotations. */
    @Documented
    @Retention(RetentionPolicy.RUNTIME)
    @Target({ElementType.TYPE, ElementType.FIELD, ElementType.METHOD})
    @interface List {

        /** The annotations. */
        Reported[] value();
    }
}
