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
package org.os890.deltabook.tests.model;

import java.math.BigDecimal;
import java.time.Instant;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

import org.os890.deltabook.api.NotReported;
import org.os890.deltabook.api.Reported;

@Entity
@Reported(order = 2)
public class Book {

    @Id
    Long id;

    String name;

    BigDecimal price;

    @ManyToOne(fetch = FetchType.LAZY)
    Genre genre;

    @NotReported
    Instant touched;

    protected Book() {}

    public Book(Long id) {
        this.id = id;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public Genre getGenre() {
        return genre;
    }

    public void update(String name, BigDecimal price, Genre genre) {
        this.name = name;
        this.price = price;
        this.genre = genre;
        this.touched = Instant.now();
    }
}
