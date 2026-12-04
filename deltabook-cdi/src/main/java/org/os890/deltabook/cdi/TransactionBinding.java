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

import jakarta.persistence.EntityTransaction;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.TransactionSynchronizationRegistry;

/**
 * How a capture follows its transaction, with the spec APIs only: a JTA transaction through the {@link
 * TransactionSynchronizationRegistry}, a JPA resource-local one through the application's signal ({@link
 * ChangeReporting#commit}, {@link ChangeReporting#rollback}, {@link ChangeReporting#completed}), as JPA has no
 * completion callback of its own.
 */
sealed interface TransactionBinding {

    /** Whether the transaction is active and not marked for rollback. */
    boolean usable();

    /** Calls the synchronization after the transaction completed. */
    void register(Synchronization synchronization);

    /** A JTA transaction. */
    record Jta(TransactionSynchronizationRegistry registry) implements TransactionBinding {

        @Override
        public boolean usable() {
            return registry.getTransactionStatus() == Status.STATUS_ACTIVE;
        }

        @Override
        public void register(Synchronization synchronization) {
            registry.registerInterposedSynchronization(synchronization);
        }
    }

    /** A JPA resource-local transaction; its synchronizations wait for the application's signal. */
    record ResourceLocal(EntityTransaction transaction, PendingCompletions pending) implements TransactionBinding {

        @Override
        public boolean usable() {
            return transaction.isActive() && !transaction.getRollbackOnly();
        }

        @Override
        public void register(Synchronization synchronization) {
            pending.add(transaction, synchronization);
        }
    }
}
