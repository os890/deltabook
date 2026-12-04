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
package org.os890.deltabook.tests.jta;

import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.SystemException;
import jakarta.transaction.Transaction;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.UserTransaction;

import org.apache.geronimo.transaction.manager.TransactionManagerImpl;
import org.hibernate.engine.transaction.jta.platform.spi.JtaPlatform;

/**
 * Hibernate's view of the Geronimo transaction manager. Test configuration of the JPA provider (a provider SPI, as an
 * application server would configure it); the library itself knows no provider.
 */
final class GeronimoJtaPlatform implements JtaPlatform {

    private static final long serialVersionUID = 1L;

    private final transient TransactionManagerImpl transactions;

    GeronimoJtaPlatform(TransactionManagerImpl transactions) {
        this.transactions = transactions;
    }

    @Override
    public TransactionManager retrieveTransactionManager() {
        return transactions;
    }

    @Override
    public UserTransaction retrieveUserTransaction() {
        return transactions;
    }

    @Override
    public Object getTransactionIdentifier(Transaction transaction) {
        return transaction;
    }

    @Override
    public boolean canRegisterSynchronization() {
        return transactions.getTransactionStatus() == Status.STATUS_ACTIVE;
    }

    @Override
    public void registerSynchronization(Synchronization synchronization) {
        try {
            transactions.getTransaction().registerSynchronization(synchronization);
        } catch (jakarta.transaction.RollbackException | SystemException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public int getCurrentStatus() throws SystemException {
        return transactions.getStatus();
    }
}
