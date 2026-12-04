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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Restricts a snapshot; both snapshots of a capture use the same filter. Three optional ways, combined with {@link
 * #and}:
 *
 * <ul>
 *   <li>{@link #includesType}: skips a whole entity without reading it ({@link #onlyTypes}).
 *   <li>{@link #restrictions()}: query restrictions, so the database reads only the matching entries ({@link
 *       #where(Class, QueryRestriction)} typesafe with JPA Criteria, {@link #where(Class, String, Map)} as a JPQL
 *       condition). A restriction of an entity applies to its table and to the tables of its reported subclasses.
 *   <li>{@link #includes}: a Java callback per entry ({@link #of}); it gets the entity, whose lazy references may be
 *       navigated: the entries of the tables it tests ({@link #testsEntities}) are loaded into the caller's persistence
 *       context, every entry the query returns. Prefer a query restriction for large tables.
 * </ul>
 *
 * <p>An entry that leaves (or enters) the filter's range during the business flow is reported as removed (or added).
 */
@FunctionalInterface
public interface SnapshotFilter {

    /** Every entry of every reported entity. */
    SnapshotFilter ALL = new SnapshotFilter() {
        @Override
        public boolean includes(Object entity) {
            return true;
        }

        @Override
        public boolean testsEntities(Class<?> tableType) {
            return false;
        }
    };

    /** Whether the entry is part of the snapshot. */
    boolean includes(Object entity);

    /**
     * Whether {@link #includes} has to see the entries of the table, i.e. whether they are loaded as entities (into the
     * caller's persistence context); otherwise the snapshot reads only their values. The default (a custom filter):
     * every table.
     */
    default boolean testsEntities(Class<?> tableType) {
        return true;
    }

    /** Whether the entity's table is part of the snapshot at all (the default: every table). */
    default boolean includesType(Class<?> entityType) {
        return true;
    }

    /** The query restrictions (the default: none). */
    default List<Restriction<?>> restrictions() {
        return List.of();
    }

    /**
     * A restriction of the snapshot query of an entity's table (and of its reported subclasses' tables): either a
     * Criteria restriction or a JPQL condition with its parameters; the restrictions of one table must be of one kind.
     *
     * @param type the entity the restriction is written for
     * @param criteria the Criteria restriction, or {@code null}
     * @param jpql the JPQL condition (the entity's alias is {@code e}), or {@code null}
     * @param parameters the named parameters of the JPQL condition
     */
    record Restriction<E>(Class<E> type, QueryRestriction<E> criteria, String jpql, Map<String, Object> parameters) {

        public Restriction {
            Objects.requireNonNull(type, "type");
            if ((criteria == null) == (jpql == null)) {
                throw new IllegalArgumentException(
                        "a restriction is either a Criteria restriction or a JPQL condition");
            }
            parameters = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
        }

        /** Whether the restriction applies to the table of the entity class. */
        public boolean appliesTo(Class<?> tableType) {
            return type.isAssignableFrom(tableType);
        }
    }

    /**
     * Only the entries of the entity (and its reported subclasses) that match the Criteria restriction are read; every
     * other entity is unrestricted.
     */
    static <E> SnapshotFilter where(Class<E> type, QueryRestriction<E> restriction) {
        Objects.requireNonNull(restriction, "restriction");
        return restricted(new Restriction<>(type, restriction, null, Map.of()));
    }

    /** Like {@link #where(Class, String, Map)}, without parameters. */
    static <E> SnapshotFilter where(Class<E> type, String jpqlCondition) {
        return where(type, jpqlCondition, Map.of());
    }

    /**
     * Only the entries of the entity (and its reported subclasses) that match the JPQL condition are read; the entity's
     * alias is {@code e} ({@code "e.genre.code = :code"}).
     */
    static <E> SnapshotFilter where(Class<E> type, String jpqlCondition, Map<String, ?> parameters) {
        Objects.requireNonNull(jpqlCondition, "jpqlCondition");
        return restricted(new Restriction<>(type, null, jpqlCondition, Map.copyOf(parameters)));
    }

    private static SnapshotFilter restricted(Restriction<?> restriction) {
        return new SnapshotFilter() {
            @Override
            public boolean includes(Object entity) {
                return true;
            }

            @Override
            public boolean testsEntities(Class<?> tableType) {
                return false;
            }

            @Override
            public List<Restriction<?>> restrictions() {
                return List.of(restriction);
            }
        };
    }

    /** Only the entries of the given type (and its subclasses) that match; every other entry is included. */
    static <E> SnapshotFilter of(Class<E> type, Predicate<? super E> predicate) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(predicate, "predicate");
        return new SnapshotFilter() {
            @Override
            public boolean includes(Object entity) {
                return !type.isInstance(entity) || predicate.test(type.cast(entity));
            }

            @Override
            public boolean testsEntities(Class<?> tableType) {
                // the table's entries may be of the type: the table is the type, a subclass or a super class of it
                return type.isAssignableFrom(tableType) || tableType.isAssignableFrom(type);
            }
        };
    }

    /** Only the tables of the given entity types (and their subclasses); every entry of them. */
    static SnapshotFilter onlyTypes(Class<?>... types) {
        Set<Class<?>> included = Set.of(types);
        return new SnapshotFilter() {
            @Override
            public boolean includes(Object entity) {
                return true;
            }

            @Override
            public boolean includesType(Class<?> entityType) {
                return included.stream().anyMatch(type -> type.isAssignableFrom(entityType));
            }

            @Override
            public boolean testsEntities(Class<?> tableType) {
                return false;
            }
        };
    }

    /** Only the tables of the entities the entity filter includes (the others are not read); every entry of them. */
    static SnapshotFilter tables(EntityFilter entities) {
        Objects.requireNonNull(entities, "entities");
        return new SnapshotFilter() {
            @Override
            public boolean includes(Object entity) {
                return true;
            }

            @Override
            public boolean includesType(Class<?> entityType) {
                return entities.includes(entityType);
            }

            @Override
            public boolean testsEntities(Class<?> tableType) {
                return false;
            }
        };
    }

    /** Both filters: an entry (a table) is included when both include it; the restrictions of both apply. */
    default SnapshotFilter and(SnapshotFilter other) {
        Objects.requireNonNull(other, "other");
        SnapshotFilter first = this;
        return new SnapshotFilter() {
            @Override
            public boolean includes(Object entity) {
                return first.includes(entity) && other.includes(entity);
            }

            @Override
            public boolean includesType(Class<?> entityType) {
                return first.includesType(entityType) && other.includesType(entityType);
            }

            @Override
            public boolean testsEntities(Class<?> tableType) {
                return first.testsEntities(tableType) || other.testsEntities(tableType);
            }

            @Override
            public List<Restriction<?>> restrictions() {
                List<Restriction<?>> both = new ArrayList<>(first.restrictions());
                both.addAll(other.restrictions());
                return List.copyOf(both);
            }
        };
    }
}
