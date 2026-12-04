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
package org.os890.deltabook.core.spi;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The configuration of the snapshot storage, by name. With the CDI integration it is MicroProfile Config (system
 * properties without an implementation); without, any lookup ({@link #of}, {@link #systemProperties()}).
 */
@FunctionalInterface
public interface StoreSettings {

    /** The name of the store ({@code memory} by default, {@code file}, or a custom store's name). */
    String STORE = "deltabook.snapshot.storage";

    /** No settings: every store uses its defaults. */
    StoreSettings NONE = name -> Optional.empty();

    /** The value of the setting, if there is one. */
    Optional<String> value(String name);

    /** The setting as a number, else the default. */
    default int intValue(String name, int defaultValue) {
        return value(name).map(String::trim).map(text -> {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException(name + " is no number: " + text, e);
            }
        }).orElse(defaultValue);
    }

    /** The settings of the map (values by their {@code toString}). */
    static StoreSettings of(Map<String, ?> values) {
        Map<String, ?> copy = Map.copyOf(values);
        return name -> Optional.ofNullable(copy.get(name)).map(Objects::toString);
    }

    /** The system properties. */
    static StoreSettings systemProperties() {
        return name -> Optional.ofNullable(System.getProperty(name));
    }
}
