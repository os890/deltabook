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

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;

import org.os890.deltabook.api.Reported;

/** A reported root of a hierarchy: {@link Service} is part of its table, {@link Bundle} has its own. */
@Entity
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@Reported(order = 6)
public class Product {

    @Id
    Long id;

    @Reported
    String label;

    protected Product() {}

    public Product(Long id, String label) {
        this.id = id;
        this.label = label;
    }
}
