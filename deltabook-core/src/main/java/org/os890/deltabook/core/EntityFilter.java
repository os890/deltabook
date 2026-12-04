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
package org.os890.deltabook.core;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import jakarta.persistence.Entity;

import org.os890.deltabook.api.Reported;

/**
 * Restricts a diff to entities, referenced by their classes (type-safe, no names): only their tables are compared and
 * reported. Unlike a {@link SnapshotFilter}, which decides what a snapshot reads, it decides what a diff of two
 * snapshots holds, so one capture can give several diffs (e.g. one report per team).
 *
 * <pre>{@code
 * EntityFilter books = EntityFilter.of(Book.class, Genre.class);
 * SnapshotDiff diff = SnapshotDiff.of(before, after, books);   // the other tables are not read at all
 * SnapshotDiff part = fullDiff.filter(books);                  // narrows an existing diff
 * }</pre>
 *
 * <p>A class stands for its table: the class itself when it has a class-level {@link Reported}, otherwise its nearest
 * reported super class (a subclass without an own {@code @Reported} is part of that table). A reported subclass has a
 * table of its own and is listed separately. The table's name is resolved as the snapshot model does: {@link
 * Reported#name()}, else the JPA entity name ({@code @Entity(name)}, else the simple class name).
 */
public final class EntityFilter {

    /** Every entity. */
    public static final EntityFilter ALL = new EntityFilter(name -> true, "all entities");

    private final Predicate<String> tables;

    private final String description;

    private EntityFilter(Predicate<String> tables, String description) {
        this.tables = tables;
        this.description = description;
    }

    /**
     * Only the tables of these entities.
     *
     * @throws IllegalArgumentException for a class that is no reported entity (no {@code @Reported} on it or a super
     *     class)
     */
    public static EntityFilter of(Class<?>... entities) {
        Set<String> names = names(entities);
        return new EntityFilter(names::contains, "only " + names);
    }

    /**
     * Every table but the ones of these entities.
     *
     * @throws IllegalArgumentException for a class that is no reported entity
     */
    public static EntityFilter excluding(Class<?>... entities) {
        Set<String> names = names(entities);
        return new EntityFilter(name -> !names.contains(name), "all but " + names);
    }

    /** The tables both filters include. */
    public EntityFilter and(EntityFilter other) {
        Objects.requireNonNull(other, "other");
        return new EntityFilter(tables.and(other.tables), description + " and " + other.description);
    }

    /** Whether the table of the given report name is included. */
    public boolean includes(String table) {
        return tables.test(table);
    }

    /** Whether the table of the entity class is included. */
    public boolean includes(Class<?> entity) {
        return tables.test(tableName(entity));
    }

    /**
     * The report name of the table of the entity class.
     *
     * @throws IllegalArgumentException for a class that is no reported entity
     */
    public static String tableName(Class<?> entity) {
        Objects.requireNonNull(entity, "entity");
        for (Class<?> type = entity; type != null; type = type.getSuperclass()) {
            Reported reported = type.getAnnotation(Reported.class);
            if (reported != null) {
                if (!reported.name().isBlank()) {
                    return reported.name();
                }
                Entity jpa = type.getAnnotation(Entity.class);
                return jpa != null && !jpa.name().isBlank() ? jpa.name() : type.getSimpleName();
            }
        }
        throw new IllegalArgumentException(
                entity.getName() + " is no reported entity (no @Reported on it or a super class)");
    }

    private static Set<String> names(Class<?>... entities) {
        Set<String> names = new LinkedHashSet<>();
        Arrays.stream(entities).forEach(entity -> names.add(tableName(entity)));
        return Set.copyOf(names);
    }

    @Override
    public String toString() {
        return "EntityFilter[" + description + "]";
    }
}
