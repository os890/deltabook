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
package org.os890.deltabook.demo.catalog;

import java.math.BigDecimal;
import java.math.RoundingMode;

import org.os890.deltabook.api.ReportConverter;

/** A price in the reports: two decimals and the currency ({@code 0.50 EUR}); no price is the null text. */
public class Euro implements ReportConverter<BigDecimal> {

    @Override
    public String toReport(BigDecimal price) {
        return price == null ? null : price.setScale(2, RoundingMode.HALF_UP).toPlainString() + " EUR";
    }
}
