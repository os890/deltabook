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
package org.os890.deltabook.core.groups;

import java.math.BigDecimal;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;

import org.os890.deltabook.api.Reported;

/** A book: its genre (also a column), author and editor (no columns) are followed for its own sheet. */
@Entity
@Reported(group = Sheets.Books.class, order = 2)
public class Book {

    @Id
    Long id;

    @Reported
    @Reported(group = Sheets.Genres.class)
    @Reported(group = Sheets.Reviews.class)
    String title;

    @Reported
    @Reported(group = Sheets.Genres.class)
    BigDecimal price;

    @Reported
    @Reported(follow = true)
    @ManyToOne(fetch = FetchType.LAZY)
    Genre genre;

    @Reported(follow = true)
    @ManyToOne(fetch = FetchType.LAZY)
    Person author;

    @Reported(follow = true)
    @ManyToOne(fetch = FetchType.LAZY)
    Person editor;

    String internal;

    protected Book() {}

    public Book(Long id, String title, BigDecimal price, Genre genre, Person author, Person editor) {
        this.id = id;
        this.title = title;
        this.price = price;
        this.genre = genre;
        this.author = author;
        this.editor = editor;
        genre.books.add(this);
    }

    public void setTitle(String title) {
        this.title = title;
    }
}
