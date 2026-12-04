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

import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Restricts a snapshot (a Java callback; both snapshots of a capture use the same filter). {@link #includesType} skips a
 * whole entity without reading it; {@link #includes} decides per entry and gets the loaded entity, whose lazy
 * references may be navigated.
 *
 * <p>Every entry of an included entity is read to be tested; a filter that should keep the database from reading
 * entries is a later query filter.
 */
@FunctionalInterface
public interface SnapshotFilter {

    /** Every entry of every reported entity. */
    SnapshotFilter ALL = entity -> true;

    /** Whether the entry is part of the snapshot. */
    boolean includes(Object entity);

    /** Whether the entity's table is part of the snapshot at all (the default: every table). */
    default boolean includesType(Class<?> entityType) {
        return true;
    }

    /** Only the entries of the given type (and its subclasses) that match; every other entry is included. */
    static <E> SnapshotFilter of(Class<E> type, Predicate<? super E> predicate) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(predicate, "predicate");
        return entity -> !type.isInstance(entity) || predicate.test(type.cast(entity));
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
        };
    }

    /** Both filters: an entry (a table) is included when both include it. */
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
        };
    }
}
