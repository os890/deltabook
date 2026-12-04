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

import org.os890.deltabook.core.model.Status;

/** Outside of the snapshots (error keys and details): null is empty, else the default converter's text. */
class CanonicalValuesTest {

    @Test
    void canonicalTexts() {
        assertThat(CanonicalValues.of(null)).isEmpty();
        assertThat(CanonicalValues.of(new BigDecimal("1453.0000"))).isEqualTo("1453");
        assertThat(CanonicalValues.of(new BigDecimal("1E+3"))).isEqualTo("1000");
        assertThat(CanonicalValues.of(new BigDecimal("0.000"))).isEqualTo("0");
        assertThat(CanonicalValues.of(LocalDate.of(2026, 1, 2))).isEqualTo("2026-01-02");
        assertThat(CanonicalValues.of(java.sql.Date.valueOf("2026-01-02"))).isEqualTo("2026-01-02");
        assertThat(CanonicalValues.of(Date.from(Instant.parse("2026-01-02T03:04:05Z"))))
                .isEqualTo("2026-01-02T03:04:05Z");
        assertThat(CanonicalValues.of(Status.ACTIVE)).isEqualTo("ACTIVE");
        assertThat(CanonicalValues.of(new byte[] {1, 2, 3})).isEqualTo("AQID");
        assertThat(CanonicalValues.of(42L)).isEqualTo("42");
    }
}
