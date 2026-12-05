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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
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

import org.os890.deltabook.core.ColumnTags;
import org.os890.deltabook.core.EntityFilter;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.core.SnapshotFilter;
import org.os890.deltabook.core.SnapshotModel;
import org.os890.deltabook.core.SnapshotSource;
import org.os890.deltabook.core.Snapshots;
import org.os890.deltabook.core.spi.SnapshotStore;
import org.os890.deltabook.core.spi.SnapshotStores;
import org.os890.deltabook.core.spi.StoreSettings;
import org.os890.deltabook.render.ReportRenderer;
import org.os890.deltabook.render.ReportRenderers;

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

    private Instance<ReportRenderer> renderers;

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
            @Any Instance<SnapshotStore> stores,
            @Any Instance<ReportRenderer> renderers) {
        this.entityManagers = entityManagers;
        this.reports = reports;
        this.columnTags = columnTags;
        this.registries = registries;
        this.stores = stores;
        this.renderers = renderers;
    }

    /** Starts a capture of every reported entity with the {@code @Default EntityManager}. */
    public ChangeCapture capture(String name) {
        return capture(name, SnapshotFilter.ALL);
    }

    /** Starts a capture restricted by the filter with the {@code @Default EntityManager}. */
    public ChangeCapture capture(String name, SnapshotFilter filter) {
        return capture(defaultEntityManager(), name, filter);
    }

    private EntityManager defaultEntityManager() {
        if (!entityManagers.isResolvable()) {
            throw new IllegalStateException("there is no (single) @Default EntityManager bean; hand the business "
                    + "flow's EntityManager to the methods of ChangeReporting that take one");
        }
        return entityManagers.get();
    }

    /** Starts a capture of every reported entity with the given {@code EntityManager}. */
    public ChangeCapture capture(EntityManager entityManager, String name) {
        return capture(entityManager, name, SnapshotFilter.ALL);
    }

    /**
     * Starts a capture: takes the snapshot before (flushing the {@code EntityManager}) and follows the transaction,
     * after whose completion the {@link ChangeReport} is fired.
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
        transaction.register(new CaptureCompletion(capture, reports, this::columnTags, renderers));
        return capture;
    }

    /** The full report of everything the reported entities hold, with the {@code @Default EntityManager}. */
    public ChangeReport fullReport(String name) {
        return fullReport(name, SnapshotFilter.ALL);
    }

    /** The full report of what the filter includes, with the {@code @Default EntityManager}. */
    public ChangeReport fullReport(String name, SnapshotFilter filter) {
        return fullReport(defaultEntityManager(), name, filter);
    }

    /**
     * A full report: the same reports as of a capture, compared with an empty snapshot, so every entry in the database
     * (that the filter includes) is added. Inside a transaction it also sees the transaction's changes, outside the
     * committed state. Returned, not fired as an event (observers of changes would see a huge change). The diff is in
     * memory; for a large database see {@link #writeFullReport}.
     */
    public ChangeReport fullReport(EntityManager entityManager, String name, SnapshotFilter filter) {
        Objects.requireNonNull(name, "name");
        StoreSettings settings = DeltabookConfig.settings();
        try (SnapshotSource snapshot = Snapshots.take(
                entityManager, model(entityManager), filter, SnapshotStores.chosen(settings, stores), settings)) {
            return new ChangeReport(
                    name,
                    ChangeReport.Outcome.COMMITTED,
                    SnapshotDiff.full(snapshot),
                    List.of(),
                    true,
                    columnTags(),
                    true)
                    .rendering(renderers);
        }
    }

    /**
     * Writes the full report of the entities the filter includes to the directory, with the {@code @Default
     * EntityManager}.
     */
    public List<Path> writeFullReport(String name, Path directory, EntityFilter entities) {
        return writeFullReport(defaultEntityManager(), name, directory, SnapshotFilter.ALL, entities);
    }

    /**
     * Writes the full report in the formats of the configuration entry {@value ChangeReport#FORMATS} (default: {@code
     * excel}); see {@link #writeFullReport(EntityManager, String, Path, SnapshotFilter, EntityFilter, String...)}.
     */
    public List<Path> writeFullReport(
            EntityManager entityManager, String name, Path directory, SnapshotFilter filter, EntityFilter entities) {
        return writeFullReport(entityManager, name, directory, filter, entities, ChangeReport.configuredFormats());
    }

    /**
     * Writes the full report in the given formats (if there are entries, e.g. {@code <name>-added.xlsx}) straight from
     * the snapshot: {@code excel} and {@code markdown} stream it, no diff in memory, and with the {@code file} store
     * (or another store that keeps its rows outside of the heap) only a chunk of entries in memory, however large the
     * database; other formats build the diff in memory. The tables the entity filter excludes are not read.
     *
     * @return the written files, in the order of the formats; none without entries
     * @throws IllegalArgumentException for an unknown format
     */
    public List<Path> writeFullReport(
            EntityManager entityManager,
            String name,
            Path directory,
            SnapshotFilter filter,
            EntityFilter entities,
            String... formats) {
        Objects.requireNonNull(name, "name");
        List<ReportRenderer> chosen = Arrays.stream(formats)
                .map(format -> ReportRenderers.named(format, renderers))
                .toList();
        StoreSettings settings = DeltabookConfig.settings();
        try (SnapshotSource snapshot = Snapshots.take(
                entityManager,
                model(entityManager),
                filter.and(SnapshotFilter.tables(entities)),
                SnapshotStores.chosen(settings, stores),
                settings)) {
            List<Path> files = new ArrayList<>();
            for (ReportRenderer renderer : chosen) {
                files.addAll(renderer.writeFull(
                        name, snapshot, entities, columnTags(), directory, ChangeReport.fileName(name)));
            }
            return files;
        }
    }

    /** Saves a snapshot of every reported entity to the file, with the {@code @Default EntityManager}. */
    public void saveSnapshot(Path file) {
        saveSnapshot(defaultEntityManager(), file, SnapshotFilter.ALL);
    }

    /**
     * Saves a snapshot to one file ({@link Snapshots#save}), to compare with later or elsewhere ({@link #compare}).
     * Taken with the configured store, so a large database stays out of memory; inside a transaction it also holds
     * that transaction's changes.
     */
    public void saveSnapshot(EntityManager entityManager, Path file, SnapshotFilter filter) {
        StoreSettings settings = DeltabookConfig.settings();
        try (SnapshotSource snapshot = Snapshots.take(
                entityManager, model(entityManager), filter, SnapshotStores.chosen(settings, stores), settings)) {
            Snapshots.save(snapshot, file);
        }
    }

    /** Compares a saved snapshot with the database now, with the {@code @Default EntityManager}. */
    public ChangeReport compare(String name, Path saved) {
        return compare(defaultEntityManager(), name, saved, SnapshotFilter.ALL);
    }

    /**
     * The report of what changed since the snapshot was saved: the saved snapshot compared with one taken now (with the
     * filter; only the tables of that one count, so a table the filter skips is not removed). Returned, not fired.
     *
     * @throws IllegalArgumentException when the file is no saved snapshot, or an entity's columns changed since
     */
    public ChangeReport compare(EntityManager entityManager, String name, Path saved, SnapshotFilter filter) {
        Objects.requireNonNull(name, "name");
        SnapshotSource before = Snapshots.load(saved);
        StoreSettings settings = DeltabookConfig.settings();
        try (SnapshotSource now = Snapshots.take(
                entityManager, model(entityManager), filter, SnapshotStores.chosen(settings, stores), settings)) {
            java.util.Set<String> tables = now.tables().stream()
                    .map(org.os890.deltabook.core.TableSource::entity)
                    .collect(java.util.stream.Collectors.toSet());
            SnapshotSource sameTables = () -> before.tables().stream()
                    .filter(table -> tables.contains(table.entity()))
                    .toList();
            return comparison(name, SnapshotDiff.of(sameTables, now));
        }
    }

    /**
     * The report of the differences of two saved snapshots, e.g. of two environments or two points in time. Returned,
     * not fired.
     *
     * @throws IllegalArgumentException when a file is no saved snapshot, or an entity's columns differ
     */
    public ChangeReport compare(String name, Path before, Path after) {
        Objects.requireNonNull(name, "name");
        return comparison(name, SnapshotDiff.of(Snapshots.load(before), Snapshots.load(after)));
    }

    private ChangeReport comparison(String name, SnapshotDiff diff) {
        return new ChangeReport(name, ChangeReport.Outcome.COMMITTED, diff, List.of(), true, columnTags())
                .rendering(renderers);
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

    /**
     * Rolls the {@code EntityManager}'s resource-local transaction back (if active) and fires the reports of its
     * captures.
     */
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
     * Fires the reports of the captures of the {@code EntityManager}'s resource-local transaction, which the
     * application has just committed or rolled back itself.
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
        PersistenceUnitTransactionType type = entityManager.getEntityManagerFactory().getTransactionType();
        if (type == PersistenceUnitTransactionType.RESOURCE_LOCAL) {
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
