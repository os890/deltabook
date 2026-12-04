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
package org.os890.deltabook.tests.infra;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityTransaction;

import org.os890.deltabook.cdi.ChangeReporting;

/**
 * Begins a transaction of the request-scoped {@code EntityManager}, commits it, or rolls it back on an exception;
 * committing and rolling back through {@link ChangeReporting}, so the reports follow the transaction.
 */
@Interceptor
@InTransaction
@Priority(Interceptor.Priority.APPLICATION)
public class TransactionInterceptor {

    @Inject
    EntityManager entityManager;

    @Inject
    ChangeReporting reporting;

    @AroundInvoke
    Object inTransaction(InvocationContext invocation) throws Exception {
        EntityTransaction transaction = entityManager.getTransaction();
        if (transaction.isActive()) {
            return invocation.proceed();
        }
        transaction.begin();
        try {
            Object result = invocation.proceed();
            // through deltabook: JPA has no completion callback for resource-local transactions
            if (transaction.getRollbackOnly()) {
                reporting.rollback(entityManager);
            } else {
                reporting.commit(entityManager);
            }
            return result;
        } catch (Exception | Error e) {
            reporting.rollback(entityManager);
            throw e;
        }
    }
}
