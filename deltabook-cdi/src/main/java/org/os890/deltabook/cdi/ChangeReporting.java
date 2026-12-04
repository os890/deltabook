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
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.PersistenceUnitTransactionType;
import jakarta.transaction.Status;
import jakarta.transaction.TransactionSynchronizationRegistry;

import org.os890.deltabook.core.SnapshotFilter;
import org.os890.deltabook.core.SnapshotModel;
import org.os890.deltabook.core.spi.SnapshotStore;
import org.os890.deltabook.core.spi.SnapshotStores;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.excel.ColumnTags;

/**
 * Starts the {@link ChangeCapture}s of business flows, with the spec APIs only (JPA, JTA, CDI). The snapshot model of a
 * persistence unit is derived once and kept as long as the persistence unit lives.
 *
 * <p>The {@code EntityManager} of a capture is the one handed in or else the application's {@code @Default}
 * {@code EntityManager} bean: it has to be the business flow's own (a container-managed, transaction-scoped one, or a
 * request-scoped one produced by the application), so the snapshots see the flow's changes. A {@link ColumnTags} bean,
 * if there is one, gives the diff reports a second header row.
 *
 * <p>The snapshots are kept by the {@linkplain org.os890.deltabook.core.spi.SnapshotStore store} the configuration
 * entry {@value org.os890.deltabook.core.spi.StoreSettings#STORE} names (MicroProfile Config, else system properties;
 * {@code memory} by default, {@code file} for JSON files, or a custom store): a CDI bean of type {@code SnapshotStore}
 * or one of the {@code ServiceLoader}. Read per capture.
 *
 * <p>The {@link ChangeReport} follows the completion of the transaction:
 *
 * <ul>
 *   <li>JTA: through the {@code TransactionSynchronizationRegistry} (a bean, else JNDI {@value #REGISTRY}).
 *   <li>JPA resource-local: JPA has no completion callback, so the application signals it, by committing and rolling
 *       back through {@link #commit}/{@link #rollback} or by calling {@link #completed} after its own commit or
 *       rollback (e.g. in its transaction interceptor). Without the signal, there is no report.
 * </ul>
 */
@ApplicationScoped
public class ChangeReporting {

    /** The JNDI name of the JTA {@code TransactionSynchronizationRegistry}. */
    public static final String REGISTRY = "java:comp/TransactionSynchronizationRegistry";

    private Instance<EntityManager> entityManagers;

    private Event<ChangeReport> reports;

    private Instance<ColumnTags> columnTags;

    private Instance<TransactionSynchronizationRegistry> registries;

    private Instance<SnapshotStore> stores;

    private final PendingCompletions pending = new PendingCompletions();

    private final Map<EntityManagerFactory, SnapshotModel> models = Collections.synchronizedMap(new WeakHashMap<>());

    /** For the container's client proxy. */
    protected ChangeReporting() {}

    @Inject
    protected ChangeReporting(
            Instance<EntityManager> entityManagers,
            Event<ChangeReport> reports,
            Instance<ColumnTags> columnTags,
            Instance<TransactionSynchronizationRegistry> registries,
            @Any Instance<SnapshotStore> stores) {
        this.entityManagers = entityManagers;
        this.reports = reports;
        this.columnTags = columnTags;
        this.registries = registries;
        this.stores = stores;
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
     * Starts a capture: takes the snapshot before (flushing the {@code EntityManager}) and follows the transaction, after
     * whose completion the {@link ChangeReport} is fired.
     *
     * @param name the name of the business flow (in the report and its file names)
     * @throws IllegalStateException when no transaction is active (or, for JTA, no registry is found), or when the
     *     reported entities are not supported ({@link SnapshotModel#of})
     */
    public ChangeCapture capture(EntityManager entityManager, String name, SnapshotFilter filter) {
        Objects.requireNonNull(entityManager, "entityManager");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(filter, "filter");
        TransactionBinding transaction = transactionOf(entityManager, name);
        StoreSettings settings = DeltabookConfig.settings();
        SnapshotStore store = SnapshotStores.chosen(settings, stores);
        ChangeCapture capture =
                new ChangeCapture(name, entityManager, model(entityManager), filter, transaction, store, settings);
        transaction.register(new CaptureCompletion(capture, reports, this::columnTags));
        return capture;
    }

    /**
     * Commits the {@code EntityManager}'s resource-local transaction and then fires the reports of its captures (after
     * a failed commit: as rolled back).
     */
    public void commit(EntityManager entityManager) {
        EntityTransaction transaction = entityManager.getTransaction();
        boolean committed = false;
        try {
            transaction.commit();
            committed = true;
        } finally {
            pending.complete(transaction, committed);
        }
    }

    /** Rolls the {@code EntityManager}'s resource-local transaction back (if active) and fires the reports of its captures. */
    public void rollback(EntityManager entityManager) {
        EntityTransaction transaction = entityManager.getTransaction();
        try {
            if (transaction.isActive()) {
                transaction.rollback();
            }
        } finally {
            pending.complete(transaction, false);
        }
    }

    /**
     * Fires the reports of the captures of the {@code EntityManager}'s resource-local transaction, which the application
     * has just committed or rolled back itself.
     *
     * @return the number of captures completed
     */
    public int completed(EntityManager entityManager, boolean committed) {
        return pending.complete(entityManager.getTransaction(), committed);
    }

    /**
     * The snapshot model of the {@code EntityManager}'s persistence unit (built once; e.g. to check the reported
     * entities).
     *
     * @throws IllegalStateException when the reported entities are not supported ({@link SnapshotModel#of})
     */
    public SnapshotModel model(EntityManager entityManager) {
        return modelOf(entityManager.getEntityManagerFactory());
    }

    /**
     * The snapshot model of the persistence unit (built once).
     *
     * @throws IllegalStateException when the reported entities are not supported ({@link SnapshotModel#of})
     */
    public SnapshotModel model(EntityManagerFactory factory) {
        // a factory bean is a client proxy: its EntityManager knows the real factory, the key of the model
        try (EntityManager entityManager = factory.createEntityManager()) {
            return model(entityManager);
        }
    }

    /** Built once per factory (the real one: an {@code EntityManager} returns it also through a client proxy). */
    private SnapshotModel modelOf(EntityManagerFactory factory) {
        SnapshotModel known = models.get(factory);
        if (known != null) {
            return known;
        }
        SnapshotModel model = SnapshotModel.of(factory.getMetamodel());
        models.put(factory, model);
        return model;
    }

    /**
     * The transaction of the capture, by the persistence unit's transaction type (JPA 3.2; a provider may hand out an
     * {@code EntityTransaction} also for a JTA unit, so that is no criterion): resource-local or JTA.
     */
    private TransactionBinding transactionOf(EntityManager entityManager, String name) {
        if (entityManager.getEntityManagerFactory().getTransactionType() == PersistenceUnitTransactionType.RESOURCE_LOCAL) {
            EntityTransaction local = entityManager.getTransaction();
            if (!local.isActive()) {
                throw noTransaction(name);
            }
            return new TransactionBinding.ResourceLocal(local, pending);
        }
        TransactionSynchronizationRegistry registry = registry();
        if (registry == null || registry.getTransactionStatus() != Status.STATUS_ACTIVE) {
            throw noTransaction(name);
        }
        if (!entityManager.isJoinedToTransaction()) {
            entityManager.joinTransaction();
        }
        return new TransactionBinding.Jta(registry);
    }

    private TransactionSynchronizationRegistry registry() {
        if (registries.isResolvable()) {
            return registries.get();
        }
        try {
            return (TransactionSynchronizationRegistry) new javax.naming.InitialContext().lookup(REGISTRY);
        } catch (javax.naming.NamingException | RuntimeException | LinkageError none) {
            return null;
        }
    }

    private static IllegalStateException noTransaction(String name) {
        return new IllegalStateException("the change capture " + name + " needs an active transaction: both "
                + "snapshots are taken in it, and the report follows its completion");
    }

    private ColumnTags columnTags() {
        return columnTags.isResolvable() ? columnTags.get() : null;
    }
}
