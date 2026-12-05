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
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

import org.os890.deltabook.api.Reported;

/**
 * Converters: the entity's ({@link Trimmed}, for its strings only), and attributes' own on a basic value, a lazy
 * reference and an embedded value; null texts: the entity's ({@code n/a}) and an attribute's own ({@code no price}).
 */
@Entity
@Reported(order = 8, converter = Trimmed.class, nullText = "n/a")
public class Offer {

    @Id
    Long id;

    @Reported
    String title;

    @Reported(converter = Money.class, nullText = "no price")
    BigDecimal price;

    @Reported(converter = GenreName.class)
    @ManyToOne(fetch = FetchType.LAZY)
    Genre genre;

    @Reported(converter = Period.class)
    @Embedded
    Validity validity;

    protected Offer() {}

    public Offer(Long id, String title, BigDecimal price, Genre genre, Validity validity) {
        this.id = id;
        this.title = title;
        this.price = price;
        this.genre = genre;
        this.validity = validity;
    }
}
