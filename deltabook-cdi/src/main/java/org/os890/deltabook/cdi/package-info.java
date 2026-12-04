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
/**
 * The CDI integration, with the spec APIs only (CDI, JPA, JTA): any CDI container and JPA provider (tested with Weld,
 * OpenWebBeans and Hibernate).
 *
 * <pre>{@code
 * @Inject ChangeReporting reporting;
 *
 * @Transactional
 * public void importBooks(List<BookData> data) {
 *     try (ChangeCapture capture = reporting.capture("book-import")) {   // the snapshot before
 *         ... business logic, capture.addError(...) ...
 *     }                                                                   // the snapshot after, the diff
 * }
 *
 * void write(@Observes ChangeReport report) {                             // after the commit (or the rollback)
 *     report.writeTo(Path.of("reports"));
 * }
 * }</pre>
 *
 * <p>The report follows the completion of the transaction: for JTA through the {@code
 * TransactionSynchronizationRegistry}; for a JPA resource-local transaction, which has no completion callback, on the
 * application's signal ({@code reporting.commit(em)}, {@code reporting.rollback(em)}, or {@code reporting.completed(em,
 * committed)} after its own commit). Transactional CDI observers would not do: without a JTA integration of the
 * container (plain Weld SE or OpenWebBeans SE), {@code during = AFTER_SUCCESS} observers are notified immediately.
 *
 * <p>{@link org.os890.deltabook.cdi.DeltabookExtension} checks the reported entities at startup.
 */
package org.os890.deltabook.cdi;
