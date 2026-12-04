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
package org.os890.deltabook.core.model;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.os890.deltabook.api.ReportConverter;

/** Two decimals and the currency; {@code null} stays {@code null} (taken as the attribute's null text). */
public class Money implements ReportConverter<BigDecimal> {

    @Override
    public String toReport(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP).toPlainString() + " EUR";
    }
}
