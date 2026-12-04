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

import java.io.PrintWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
import javax.sql.DataSource;
import javax.sql.XAConnection;
import jakarta.transaction.Status;
import jakarta.transaction.Synchronization;
import jakarta.transaction.Transaction;
import jakarta.transaction.TransactionManager;

import org.h2.jdbcx.JdbcDataSource;

/**
 * A JTA data source for the tests (what an application server's connection pool does): inside a JTA transaction, one
 * H2 XA connection per transaction, enlisted in it (so the transaction manager commits or rolls it back) and closed
 * after its completion; outside, a plain connection.
 */
final class EnlistingDataSource implements DataSource {

    private final JdbcDataSource h2;

    private final TransactionManager transactions;

    private final Map<Transaction, Connection> connections = new ConcurrentHashMap<>();

    EnlistingDataSource(JdbcDataSource h2, TransactionManager transactions) {
        this.h2 = h2;
        this.transactions = transactions;
    }

    @Override
    public Connection getConnection() throws SQLException {
        Transaction transaction;
        try {
            transaction = transactions.getTransaction();
            if (transaction == null || transaction.getStatus() != Status.STATUS_ACTIVE) {
                return h2.getConnection();
            }
        } catch (jakarta.transaction.SystemException e) {
            throw new SQLException(e);
        }
        Connection known = connections.get(transaction);
        if (known != null) {
            return known;
        }
        XAConnection xa = h2.getXAConnection();
        try {
            Connection handle = xa.getConnection();
            transaction.enlistResource(xa.getXAResource());
            transaction.registerSynchronization(new Synchronization() {
                @Override
                public void beforeCompletion() {}

                @Override
                public void afterCompletion(int status) {
                    connections.remove(transaction);
                    try {
                        xa.close();
                    } catch (SQLException ignored) {
                        // the transaction has completed anyway
                    }
                }
            });
            Connection unclosable = unclosable(handle);
            connections.put(transaction, unclosable);
            return unclosable;
        } catch (jakarta.transaction.RollbackException | jakarta.transaction.SystemException e) {
            xa.close();
            throw new SQLException(e);
        }
    }

    /** The provider closes its connection after a statement; the transaction's connection stays open until the end. */
    private static Connection unclosable(Connection connection) {
        return (Connection) Proxy.newProxyInstance(
                Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (proxy, method, arguments) -> {
                    if (method.getName().equals("close")) {
                        return null;
                    }
                    if (method.getName().equals("isClosed")) {
                        return false;
                    }
                    try {
                        return method.invoke(connection, arguments);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
    }

    @Override
    public Connection getConnection(String user, String password) throws SQLException {
        return getConnection();
    }

    @Override
    public PrintWriter getLogWriter() {
        return null;
    }

    @Override
    public void setLogWriter(PrintWriter out) {}

    @Override
    public void setLoginTimeout(int seconds) {}

    @Override
    public int getLoginTimeout() {
        return 0;
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        throw new SQLFeatureNotSupportedException();
    }

    @Override
    public <T> T unwrap(Class<T> type) throws SQLException {
        throw new SQLException("no wrapper of " + type);
    }

    @Override
    public boolean isWrapperFor(Class<?> type) {
        return false;
    }
}
