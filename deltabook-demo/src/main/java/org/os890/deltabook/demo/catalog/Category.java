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

import java.util.HashSet;
import java.util.Set;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;

import org.os890.deltabook.api.ReportKey;
import org.os890.deltabook.api.Reported;

/**
 * A product category, identified in the reports by its code. Its sheet follows its products, which add their names to
 * it ({@code Product.name}).
 */
@Entity
@Reported(order = 1)
public class Category {

    @Id
    @GeneratedValue
    Long id;

    @ReportKey
    @Column(unique = true, nullable = false)
    String code;

    @Reported(follow = true)
    @OneToMany(mappedBy = "category")
    Set<Product> products = new HashSet<>();

    protected Category() {}

    public Category(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
