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
package org.os890.deltabook.cdi;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Event;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.hibernate.engine.spi.SessionImplementor;

import org.os890.deltabook.core.HibernateSessions;
import org.os890.deltabook.core.SnapshotFilter;
import org.os890.deltabook.core.SnapshotModel;
import org.os890.deltabook.excel.ColumnTags;

/**
 * Starts the {@link ChangeCapture}s of business flows. The snapshot model of a persistence unit is derived at its first
 * capture and kept as long as the persistence unit lives.
 *
 * <p>The {@code EntityManager} of a capture is the one handed in or else the application's {@code @Default}
 * {@code EntityManager} bean: it has to be the business flow's own (a container-managed, transaction-scoped one, or a
 * request-scoped one produced by the application), so the snapshots see the flow's changes. A {@link ColumnTags} bean,
 * if there is one, gives the diff reports a second header row.
 */
@ApplicationScoped
public class ChangeReporting {

    private Instance<EntityManager> entityManagers;

    private Event<ChangeReport> reports;

    private Instance<ColumnTags> columnTags;

    private final Map<Object, SnapshotModel> models = Collections.synchronizedMap(new WeakHashMap<>());

    /** For the container's client proxy. */
    protected ChangeReporting() {}

    @Inject
    protected ChangeReporting(
            Instance<EntityManager> entityManagers, Event<ChangeReport> reports, Instance<ColumnTags> columnTags) {
        this.entityManagers = entityManagers;
        this.reports = reports;
        this.columnTags = columnTags;
    }

    /** Starts a capture of every reported entity with the {@code @Default EntityManager}. */
    public ChangeCapture capture(String name) {
        return capture(name, SnapshotFilter.ALL);
    }

    /** Starts a capture restricted by the filter with the {@code @Default EntityManager}. */
    public ChangeCapture capture(String name, SnapshotFilter filter) {
        if (!entityManagers.isResolvable()) {
            throw new IllegalStateException("there is no (single) @Default EntityManager bean; hand the business "
                    + "flow's EntityManager to ChangeReporting.capture(EntityManager, String, SnapshotFilter)");
        }
        return capture(entityManagers.get(), name, filter);
    }

    /** Starts a capture of every reported entity with the given {@code EntityManager}. */
    public ChangeCapture capture(EntityManager entityManager, String name) {
        return capture(entityManager, name, SnapshotFilter.ALL);
    }

    /**
     * Starts a capture: takes the snapshot before (flushing the {@code EntityManager}) and registers for the completion
     * of the transaction, after which the {@link ChangeReport} is fired.
     *
     * @param name the name of the business flow (in the report and its file names)
     * @throws IllegalStateException when no transaction is active, or when the reported entities are not supported
     *     ({@link SnapshotModel#of})
     */
    public ChangeCapture capture(EntityManager entityManager, String name, SnapshotFilter filter) {
        Objects.requireNonNull(entityManager, "entityManager");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(filter, "filter");
        SessionImplementor session = HibernateSessions.of(entityManager);
        if (!session.isTransactionInProgress()) {
            throw new IllegalStateException("the change capture " + name + " needs an active transaction: both "
                    + "snapshots are taken in it, and the report follows its completion");
        }
        SnapshotModel model = models.computeIfAbsent(
                session.getSessionFactory(), factory -> SnapshotModel.of(entityManager.getMetamodel()));
        ChangeCapture capture = new ChangeCapture(name, entityManager, model, filter);
        session.getTransactionCoordinator()
                .getLocalSynchronizations()
                .registerSynchronization(new CaptureCompletion(capture, reports, this::columnTags));
        return capture;
    }

    /** The snapshot model of the {@code EntityManager}'s persistence unit (e.g. to check the reported entities). */
    public SnapshotModel model(EntityManager entityManager) {
        SessionImplementor session = HibernateSessions.of(entityManager);
        return models.computeIfAbsent(
                session.getSessionFactory(), factory -> SnapshotModel.of(entityManager.getMetamodel()));
    }

    private ColumnTags columnTags() {
        return columnTags.isResolvable() ? columnTags.get() : null;
    }
}
