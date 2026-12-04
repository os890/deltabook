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

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Base64;
import java.util.Calendar;
import java.util.Date;
import java.util.StringJoiner;

/**
 * The converter of every attribute without one of its own: {@code null} is the attribute's {@link Reported#nullText()}
 * (by default {@value #NULL}), every other value its {@code toString}, but for the values whose {@code toString} is not
 * stable or not canonical:
 *
 * <ul>
 *   <li>decimals lose trailing zeros and never use exponents ({@code 1453.0000} → {@code 1453}, {@code 1E+3} → {@code
 *       1000});
 *   <li>enums are their name (also with an overridden {@code toString});
 *   <li>byte arrays are Base64, other arrays their elements ({@code [1, 2]}) instead of their identity;
 *   <li>legacy dates are ISO, independent of the JVM's time zone ({@code java.sql.Date} → {@code 2026-01-02}, {@code
 *       java.util.Date} and {@code Calendar} → the instant).
 * </ul>
 *
 * <p>Choosing it explicitly ({@code @Reported(converter = DefaultReportConverter.class)}) is the same as choosing none:
 * a reference is still its referenced entry's key, an embedded value still flattened.
 */
public class DefaultReportConverter implements ReportConverter<Object> {

    /** The default text of {@code null} ({@link Reported#nullText()}). */
    public static final String NULL = "-";

    /** The shared instance. */
    public static final DefaultReportConverter INSTANCE = new DefaultReportConverter();

    /** {@value #NULL} for {@code null} (in a snapshot: the attribute's {@link Reported#nullText()}). */
    @Override
    public String toReport(Object value) {
        return value == null ? NULL : text(value);
    }

    /** The text of a value that is not {@code null}. */
    public static String text(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal.signum() == 0 ? "0" : decimal.stripTrailingZeros().toPlainString();
        }
        if (value instanceof Enum<?> constant) {
            return constant.name();
        }
        if (value instanceof byte[] bytes) {
            return Base64.getEncoder().encodeToString(bytes);
        }
        if (value instanceof Object[] array) {
            return Arrays.deepToString(array);
        }
        if (value.getClass().isArray()) {
            StringJoiner elements = new StringJoiner(", ", "[", "]");
            for (int i = 0; i < Array.getLength(value); i++) {
                elements.add(String.valueOf(Array.get(value, i)));
            }
            return elements.toString();
        }
        if (value instanceof java.sql.Date date) {
            return date.toLocalDate().toString();
        }
        if (value instanceof java.sql.Time time) {
            return time.toLocalTime().toString();
        }
        if (value instanceof Date date) {
            return date.toInstant().toString();
        }
        if (value instanceof Calendar calendar) {
            return calendar.toInstant().toString();
        }
        return value.toString();
    }
}
