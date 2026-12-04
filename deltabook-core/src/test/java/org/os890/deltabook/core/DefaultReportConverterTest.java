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
package org.os890.deltabook.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Date;

import org.junit.jupiter.api.Test;

import org.os890.deltabook.api.DefaultReportConverter;
import org.os890.deltabook.core.model.Status;

class DefaultReportConverterTest {

    private final DefaultReportConverter converter = DefaultReportConverter.INSTANCE;

    @Test
    void nullIsMarked() {
        assertThat(converter.toReport(null)).isEqualTo("-").isEqualTo(DefaultReportConverter.NULL);
    }

    @Test
    void toStringButStableAndCanonicalWhereToStringIsNot() {
        assertThat(converter.toReport("text")).isEqualTo("text");
        assertThat(converter.toReport(42L)).isEqualTo("42");
        assertThat(converter.toReport(new BigDecimal("1453.0000"))).isEqualTo("1453");
        assertThat(converter.toReport(new BigDecimal("1E+3"))).isEqualTo("1000");
        assertThat(converter.toReport(LocalDate.of(2026, 1, 2))).isEqualTo("2026-01-02");
        assertThat(converter.toReport(java.sql.Date.valueOf("2026-01-02"))).isEqualTo("2026-01-02");
        assertThat(converter.toReport(Date.from(Instant.parse("2026-01-02T03:04:05Z"))))
                .isEqualTo("2026-01-02T03:04:05Z");
        assertThat(converter.toReport(Status.ACTIVE)).isEqualTo("ACTIVE");
        assertThat(converter.toReport(new byte[] {1, 2, 3})).isEqualTo("AQID");
        assertThat(converter.toReport(new int[] {1, 2})).isEqualTo("[1, 2]");
        assertThat(converter.toReport(new String[] {"a", null})).isEqualTo("[a, null]");
    }
}
