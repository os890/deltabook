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
package org.os890.deltabook.cdi;

import java.util.Optional;

import org.os890.deltabook.core.spi.StoreSettings;

/**
 * The configuration of deltabook: MicroProfile Config when its API and an implementation are there (system properties
 * are one of its sources), otherwise the system properties. Read on every use, so a changed value takes effect.
 */
final class DeltabookConfig {

    private static final boolean MICROPROFILE = present("org.eclipse.microprofile.config.ConfigProvider");

    private DeltabookConfig() {}

    /** The value of the entry. */
    static Optional<String> value(String name) {
        if (MICROPROFILE) {
            try {
                // a live system property too: an implementation may have copied them at its start
                return MicroProfile.value(name).or(() -> Optional.ofNullable(System.getProperty(name)));
            } catch (RuntimeException | LinkageError | java.util.ServiceConfigurationError noImplementation) {
                // the API without an implementation: the system properties
            }
        }
        return Optional.ofNullable(System.getProperty(name));
    }

    /** The settings of the snapshot stores. */
    static StoreSettings settings() {
        return DeltabookConfig::value;
    }

    private static boolean present(String type) {
        try {
            Class.forName(type, false, DeltabookConfig.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError absent) {
            return false;
        }
    }

    /** Only loaded when the MicroProfile Config API is there. */
    private static final class MicroProfile {

        static Optional<String> value(String name) {
            return org.eclipse.microprofile.config.ConfigProvider.getConfig().getOptionalValue(name, String.class);
        }
    }
}
