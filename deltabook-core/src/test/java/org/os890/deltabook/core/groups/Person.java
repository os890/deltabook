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

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

import org.os890.deltabook.api.Reported;

/**
 * A person, not reported itself: adds its name and initials to the books' sheet, which reaches it as author and as
 * editor. The name is a column per path; the initials are added once, along the first path: the author's.
 */
@Entity
public class Person {

    @Id
    Long id;

    @Reported(group = Sheets.Books.class, useAsMultiColumn = true)
    String name;

    @Reported(group = Sheets.Books.class, addPrefix = true)
    String initials;

    protected Person() {}

    public Person(Long id, String name, String initials) {
        this.id = id;
        this.name = name;
        this.initials = initials;
    }
}
