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
import java.time.Instant;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

import org.os890.deltabook.api.Reported;

/** Key: the assigned {@code @Id}; an embedded validity, a lazy reference and a technical timestamp. */
@Entity
@Reported(order = 2)
public class Book {

    @Id
    Long id;

    @Reported
    String name;

    @Reported
    BigDecimal price;

    @Reported
    @Embedded
    Validity validity;

    @Reported
    @ManyToOne(fetch = FetchType.LAZY)
    Genre genre;

    @Reported
    @Enumerated(EnumType.STRING)
    Status status = Status.DRAFT;

    Instant touched; // not a column

    protected Book() {}

    public Book(Long id, String name, BigDecimal price, Validity validity, Genre genre) {
        this.id = id;
        this.name = name;
        this.price = price;
        this.validity = validity;
        this.genre = genre;
    }

    public Long getId() {
        return id;
    }

    public Genre getGenre() {
        return genre;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public void touch() {
        this.touched = Instant.now();
    }
}
