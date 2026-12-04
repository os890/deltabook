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
package org.os890.deltabook.core;

import java.util.Objects;

/**
 * A column of a snapshot table: the attribute's name ({@code embedded.attribute} for an attribute of an embedded
 * value).
 *
 * @param name the column's name
 * @param key whether the column is part of the key
 */
public record Column(String name, boolean key) {

    public Column {
        Objects.requireNonNull(name, "name");
    }
}
