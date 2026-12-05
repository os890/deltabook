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
import java.time.Instant;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

import org.os890.deltabook.api.ReportKey;
import org.os890.deltabook.api.Reported;

/** A product, identified in the reports by its SKU; its category appears as the category's code. */
@Entity
@Reported(order = 2)
public class Product {

    @Id
    @GeneratedValue
    Long id;

    @ReportKey
    @Column(unique = true, nullable = false)
    String sku;

    /** A column of its own sheet, and of its category's sheet ({@code Product.name}: the names of its products). */
    @Reported
    @Reported(group = Category.class, addPrefix = true)
    String name;

    /** Always two decimals and the currency in the reports. */
    @Reported(converter = Euro.class)
    BigDecimal price;

    @Reported
    @ManyToOne
    Category category;

    /** Changes with every import: no @Reported, so not part of the reports. */
    Instant lastImported;

    protected Product() {}

    public Product(String sku) {
        this.sku = sku;
    }

    public String getSku() {
        return sku;
    }

    public void update(String name, BigDecimal price, Category category, Instant imported) {
        this.name = name;
        this.price = price;
        this.category = category;
        this.lastImported = imported;
    }
}
