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
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.TreeMap;
import java.util.stream.Stream;
import jakarta.persistence.EntityManager;

import org.hibernate.FlushMode;
import org.hibernate.Hibernate;
import org.hibernate.Session;

/**
 * Takes snapshots inside the caller's transaction (Hibernate).
 *
 * <p>The caller's session is flushed first, so the snapshot sees every change of the transaction so far. The entries
 * are then read by a short-lived, read-only child session that shares the caller's JDBC connection: it sees the flushed,
 * uncommitted state, and it leaves the caller's persistence context alone (no entity is added, none is detached). The
 * child session is cleared every {@value #CLEAR_EVERY} entries, so a large table does not stay in memory as entities;
 * the snapshot itself holds only canonical text.
 *
 * <p>Changes made by bulk statements ({@code UPDATE … SET} in JPQL or SQL) are seen as well, as they are in the
 * database.
 */
public final class Snapshots {

    /** Entries read before the child session is cleared. */
    static final int CLEAR_EVERY = 1000;

    private Snapshots() {}

    /** A snapshot of every reported entity. */
    public static Snapshot take(EntityManager entityManager, SnapshotModel model) {
        return take(entityManager, model, SnapshotFilter.ALL);
    }

    /**
     * A snapshot of the reported entities, restricted by the filter.
     *
     * @throws IllegalStateException when two entries of an entity have the same key
     */
    public static Snapshot take(EntityManager entityManager, SnapshotModel model, SnapshotFilter filter) {
        return take(entityManager, model, filter, CLEAR_EVERY);
    }

    static Snapshot take(EntityManager entityManager, SnapshotModel model, SnapshotFilter filter, int clearEvery) {
        Objects.requireNonNull(filter, "filter");
        Session session = HibernateSessions.of(entityManager);
        session.flush();
        try (Session reader = session.sessionWithOptions()
                .connection()
                .flushMode(FlushMode.MANUAL)
                .readOnly(true)
                .noInterceptor()
                .openSession()) {
            List<SnapshotTable> tables = new ArrayList<>();
            for (SnapshotModel.Table<?> table : model.tables()) {
                if (filter.includesType(table.type())) {
                    tables.add(read(reader, table, filter, clearEvery));
                }
            }
            return new Snapshot(tables);
        }
    }

    private static <E> SnapshotTable read(
            Session reader, SnapshotModel.Table<E> table, SnapshotFilter filter, int clearEvery) {
        TreeMap<Key, List<String>> rows = new TreeMap<>();
        int read = 0;
        try (Stream<E> entries = reader.createQuery("select e from " + table.jpaName() + " e", table.type())
                .getResultStream()) {
            Iterator<E> iterator = entries.iterator();
            while (iterator.hasNext()) {
                Object entry = Hibernate.unproxy(iterator.next());
                if (table.owns(entry) && filter.includes(entry)) {
                    List<String> values = table.valuesOf(entry);
                    Key key = table.keyOf(values);
                    if (rows.put(key, values) != null) {
                        throw new IllegalStateException(table.name() + ": two entries with the key " + key);
                    }
                }
                if (++read % clearEvery == 0) {
                    reader.clear();
                }
            }
        }
        return new SnapshotTable(table.name(), table.snapshotColumns(), rows);
    }
}
