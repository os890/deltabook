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

import java.util.Map;
import java.util.UUID;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.TransactionSynchronizationRegistry;

import org.apache.geronimo.transaction.manager.TransactionManagerImpl;
import org.h2.jdbcx.JdbcDataSource;

/**
 * A JTA environment for CDI SE (what an application server provides): the Geronimo transaction manager, published as
 * the {@code TransactionSynchronizationRegistry} bean (which deltabook uses), an XA data source and the JTA persistence
 * unit with a request-scoped {@code @Jta EntityManager}.
 */
@ApplicationScoped
public class JtaPersistence {

    private TransactionManagerImpl transactions;

    private EntityManagerFactory factory;

    @PostConstruct
    void start() {
        try {
            transactions = new TransactionManagerImpl();
        } catch (javax.transaction.xa.XAException e) {
            throw new IllegalStateException(e);
        }
        String url = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        // the schema, through the resource-local unit (no DDL inside XA transactions)
        Persistence.createEntityManagerFactory("deltabook-tests", Map.of("jakarta.persistence.jdbc.url", url))
                .close();
        JdbcDataSource h2 = new JdbcDataSource();
        h2.setURL(url);
        h2.setUser("sa");
        factory = Persistence.createEntityManagerFactory(
                "deltabook-jta",
                Map.of(
                        "jakarta.persistence.jtaDataSource", new EnlistingDataSource(h2, transactions),
                        "hibernate.transaction.jta.platform", new GeronimoJtaPlatform(transactions)));
    }

    @PreDestroy
    void stop() {
        factory.close();
    }

    public TransactionManager transactions() {
        return transactions;
    }

    public EntityManagerFactory factory() {
        return factory;
    }

    @Produces
    TransactionSynchronizationRegistry registry() {
        return transactions;
    }

    @Produces
    @Jta
    @RequestScoped
    EntityManager entityManager() {
        return factory.createEntityManager();
    }

    void close(@Disposes @Jta EntityManager entityManager) {
        entityManager.close();
    }
}
