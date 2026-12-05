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

import java.util.HashSet;
import java.util.Set;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;

import org.os890.deltabook.api.ReportKey;
import org.os890.deltabook.api.Reported;

/**
 * A genre: adds its code and name to the books' sheet; its shelf is followed for the books' sheet, its books for its
 * own sheet (neither is a column).
 */
@Entity
@Reported(group = Sheets.Genres.class, order = 1)
public class Genre {

    @Id
    @GeneratedValue
    Long id;

    @ReportKey
    @Reported(group = Sheets.Books.class, addPrefix = true)
    String code;

    @Reported
    @Reported(group = Sheets.Books.class)
    String name;

    @Reported(follow = true, group = Sheets.Books.class)
    @ManyToOne(fetch = FetchType.LAZY)
    Shelf shelf;

    @Reported(follow = true)
    @OneToMany(mappedBy = "genre")
    Set<Book> books = new HashSet<>();

    protected Genre() {}

    public Genre(String code, String name, Shelf shelf) {
        this.code = code;
        this.name = name;
        this.shelf = shelf;
    }

    public void setName(String name) {
        this.name = name;
    }
}
