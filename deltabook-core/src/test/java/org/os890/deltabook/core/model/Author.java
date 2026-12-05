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

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.OrderColumn;

import org.os890.deltabook.api.Reported;

/** Collections: reported ones (basic, ordered, references, embeddables with and without converter) and one not. */
@Entity
@Reported(order = 10)
public class Author {

    @Id
    Long id;

    @Reported
    String name;

    @Reported
    @ElementCollection
    @CollectionTable(name = "author_alias")
    Set<String> aliases = new HashSet<>();

    @Reported
    @ElementCollection
    @CollectionTable(name = "author_pseudonym")
    @OrderColumn(name = "pos")
    List<String> pseudonyms = new ArrayList<>();

    @Reported(name = "genre codes")
    @ManyToMany
    @JoinTable(name = "author_genre")
    Set<Genre> genres = new HashSet<>();

    @Reported(converter = Period.class)
    @ElementCollection
    @CollectionTable(name = "author_period")
    Set<Validity> periods = new HashSet<>();

    @Reported
    @ElementCollection
    @CollectionTable(name = "author_stay")
    Set<Validity> stays = new HashSet<>();

    /** Not reported: no column. */
    @ElementCollection
    @CollectionTable(name = "author_note")
    Set<String> notes = new HashSet<>();

    protected Author() {}

    public Author(Long id, String name) {
        this.id = id;
        this.name = name;
    }

    public Set<String> aliases() {
        return aliases;
    }

    public List<String> pseudonyms() {
        return pseudonyms;
    }

    public Set<Genre> genres() {
        return genres;
    }

    public Set<Validity> periods() {
        return periods;
    }

    public Set<Validity> stays() {
        return stays;
    }

    public Set<String> notes() {
        return notes;
    }
}
