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

import java.util.List;
import java.util.function.IntSupplier;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.SystemException;

import org.os890.deltabook.cdi.ChangeCapture;
import org.os890.deltabook.cdi.ChangeReporting;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.tests.flow.BookData;
import org.os890.deltabook.tests.flow.BookUpdates;
import org.os890.deltabook.tests.model.Genre;

/** The book import in a JTA transaction: no signal to deltabook, the reports follow the JTA transaction. */
@ApplicationScoped
public class JtaBookImport {

    @Inject
    @Jta
    EntityManager entityManager;

    @Inject
    ChangeReporting reporting;

    @Inject
    JtaPersistence jta;

    /** Imports the books; returns the number of reports observed before the commit. */
    @ActivateRequestContext
    @InJtaTransaction
    public int run(List<BookData> books, IntSupplier reportsSoFar) {
        try (ChangeCapture capture = reporting.capture(entityManager, "jta-import")) {
            BookUpdates.apply(entityManager, books, capture, null, false);
        }
        return reportsSoFar.getAsInt();
    }

    /** Marks the transaction for rollback before closing: closing takes no snapshot. */
    @ActivateRequestContext
    @InJtaTransaction
    public void runMarkedForRollback(List<BookData> books) throws SystemException {
        try (ChangeCapture capture = reporting.capture(entityManager, "jta-marked")) {
            BookUpdates.apply(entityManager, books, capture, null, true);
            capture.addError(ReportError.of("given up"));
            jta.transactions().setRollbackOnly();
        }
    }

    /** A capture without a JTA transaction. */
    @ActivateRequestContext
    public void runWithoutTransaction() {
        reporting.capture(entityManager, "no-transaction").close();
    }

    /** Persists a genre inside a JTA transaction of the caller (for reading it back). */
    @ActivateRequestContext
    @InJtaTransaction
    public void addGenre(String code) {
        entityManager.persist(new Genre(code, "Genre " + code));
    }
}
