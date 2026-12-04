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

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

/**
 * A typesafe restriction of the snapshot query of an entity (JPA Criteria): the database reads only the matching
 * entries. Used with {@link SnapshotFilter#where(Class, QueryRestriction)}.
 *
 * <pre>{@code
 * SnapshotFilter.where(Book.class, (cb, book) -> cb.equal(book.get(Book_.genre).get(Genre_.code), "A"))
 * }</pre>
 *
 * @param <E> the entity (the root of the snapshot query; also for the table of a reported subclass)
 */
@FunctionalInterface
public interface QueryRestriction<E> {

    /** The condition the snapshot query's entries must fulfil. */
    Predicate toPredicate(CriteriaBuilder builder, Root<E> root);
}
