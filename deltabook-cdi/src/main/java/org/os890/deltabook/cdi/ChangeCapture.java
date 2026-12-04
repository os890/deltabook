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

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import jakarta.persistence.EntityManager;

import org.hibernate.engine.spi.SessionImplementor;
import org.hibernate.resource.transaction.spi.TransactionStatus;

import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.core.Snapshot;
import org.os890.deltabook.core.SnapshotDiff;
import org.os890.deltabook.core.HibernateSessions;
import org.os890.deltabook.core.SnapshotFilter;
import org.os890.deltabook.core.SnapshotModel;
import org.os890.deltabook.core.Snapshots;
import org.os890.deltabook.excel.ColumnTags;

/**
 * The changes of one business flow inside one transaction: the snapshot before is taken when the capture starts
 * ({@link ChangeReporting#capture}), the snapshot after when it is closed; the errors are added by the business code.
 * After the transaction completed, a {@link ChangeReport} is fired: on a commit with the diff and the errors, on a
 * rollback with the errors only.
 *
 * <p>Close it inside the transaction (try-with-resources around the business logic). When the transaction is already
 * marked for rollback, closing takes no snapshot. Changes after closing are not part of the diff.
 */
public final class ChangeCapture implements AutoCloseable {

    private enum State {
        OPEN,
        CLOSED,
        COMPLETED
    }

    private final String name;

    private final EntityManager entityManager;

    private final SnapshotModel model;

    private final SnapshotFilter filter;

    private final List<ReportError> errors = new CopyOnWriteArrayList<>();

    private volatile State state = State.OPEN;

    private Snapshot before;

    private SnapshotDiff diff;

    ChangeCapture(String name, EntityManager entityManager, SnapshotModel model, SnapshotFilter filter) {
        this.name = name;
        this.entityManager = entityManager;
        this.model = model;
        this.filter = filter;
        this.before = Snapshots.take(entityManager, model, filter);
    }

    /** The name of the business flow. */
    public String name() {
        return name;
    }

    /**
     * Adds an error to the errors report.
     *
     * @throws IllegalStateException when the transaction has completed
     */
    public ChangeCapture addError(ReportError error) {
        Objects.requireNonNull(error, "error");
        if (state == State.COMPLETED) {
            throw new IllegalStateException("the transaction of the change capture " + name + " has completed");
        }
        errors.add(error);
        return this;
    }

    /** Adds an error with only a message. */
    public ChangeCapture addError(String message) {
        return addError(ReportError.of(message));
    }

    /** The errors added so far. */
    public List<ReportError> errors() {
        return List.copyOf(errors);
    }

    public boolean hasErrors() {
        return !errors.isEmpty();
    }

    /** The diff, once the capture is closed (empty when closing took no snapshot). */
    public synchronized Optional<SnapshotDiff> diff() {
        return Optional.ofNullable(diff);
    }

    /** Takes the snapshot after (flushing the {@code EntityManager}) and computes the diff; only once. */
    @Override
    public synchronized void close() {
        if (state != State.OPEN) {
            return;
        }
        state = State.CLOSED;
        Snapshot first = before;
        before = null;
        if (usable()) {
            diff = SnapshotDiff.of(first, Snapshots.take(entityManager, model, filter));
        }
    }

    /** Ends the capture with the completion of its transaction and gives its report. */
    synchronized ChangeReport complete(boolean committed, ColumnTags tags) {
        boolean closed = state == State.CLOSED;
        state = State.COMPLETED;
        before = null;
        return new ChangeReport(
                name,
                committed ? ChangeReport.Outcome.COMMITTED : ChangeReport.Outcome.ROLLED_BACK,
                committed ? diff : null,
                List.copyOf(errors),
                closed,
                tags);
    }

    /** Whether the transaction is still active and not marked for rollback. */
    private boolean usable() {
        SessionImplementor session = HibernateSessions.of(entityManager);
        if (!session.isOpen() || !session.isTransactionInProgress()) {
            return false;
        }
        TransactionStatus status =
                session.getTransactionCoordinator().getTransactionDriverControl().getStatus();
        return status != TransactionStatus.MARKED_ROLLBACK;
    }
}
