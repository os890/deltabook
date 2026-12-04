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
package org.os890.deltabook.api;

/**
 * Converts the value of an entity's attribute to its text in the snapshots and reports, chosen with {@link
 * Reported#converter()}. The text is also what the diff compares and what a key is built of: a converter decides when
 * two values are equal (one that rounds hides changes below its precision).
 *
 * <p>An implementation needs a no-argument constructor (it may be non-public); one instance per persistence unit is
 * used by every thread, so it should be stateless. Its type argument is checked against the attribute's type when the
 * snapshot model is built: a {@code ReportConverter<LocalDate>} on a {@code BigDecimal} attribute fails there.
 *
 * <pre>{@code
 * public class Money implements ReportConverter<BigDecimal> {
 *     public String toReport(BigDecimal value) {
 *         // null: the null text
 *         return value == null ? null : value.setScale(2, RoundingMode.HALF_UP).toPlainString();
 *     }
 * }
 * }</pre>
 *
 * @param <T> the type of the attribute's values (for a reference: the referenced entity, loaded)
 */
@FunctionalInterface
public interface ReportConverter<T> {

    /**
     * The text of the value; also called with {@code null}. A {@code null} result is taken as the attribute's {@link
     * Reported#nullText()}: return {@code null} for {@code null} to keep the configured text, or a text of your own.
     */
    String toReport(T value);
}
