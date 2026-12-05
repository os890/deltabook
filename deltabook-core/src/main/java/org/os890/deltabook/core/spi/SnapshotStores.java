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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import org.os890.deltabook.core.store.MemorySnapshotStore;

/** Finds the snapshot stores: the given ones (e.g. CDI beans) first, then the {@link ServiceLoader}'s. */
public final class SnapshotStores {

    /** The name of the default store. */
    public static final String DEFAULT = MemorySnapshotStore.NAME;

    private SnapshotStores() {}

    /** The store the settings choose ({@value StoreSettings#STORE}, by default {@value #DEFAULT}). */
    public static SnapshotStore chosen(StoreSettings settings, Iterable<? extends SnapshotStore> given) {
        return named(settings.value(StoreSettings.STORE).map(String::trim).orElse(DEFAULT), given);
    }

    /**
     * The store of the name.
     *
     * @throws IllegalArgumentException when there is none, with the names there are
     */
    public static SnapshotStore named(String name, Iterable<? extends SnapshotStore> given) {
        Map<String, SnapshotStore> stores = available(given);
        SnapshotStore store = stores.get(name);
        if (store == null) {
            throw new IllegalArgumentException(
                    "no snapshot store named '" + name + "' (" + StoreSettings.STORE + "); there are "
                            + stores.keySet());
        }
        return store;
    }

    /** Every store by its name: a given one wins over a {@link ServiceLoader} one of the same name. */
    public static Map<String, SnapshotStore> available(Iterable<? extends SnapshotStore> given) {
        Map<String, SnapshotStore> stores = new LinkedHashMap<>();
        given.forEach(store -> stores.putIfAbsent(store.name(), store));
        List<ClassLoader> loaders = new ArrayList<>();
        if (Thread.currentThread().getContextClassLoader() != null) {
            loaders.add(Thread.currentThread().getContextClassLoader());
        }
        loaders.add(SnapshotStores.class.getClassLoader());
        for (ClassLoader loader : loaders) {
            for (ServiceLoader.Provider<SnapshotStore> provider :
                    ServiceLoader.load(SnapshotStore.class, loader).stream().toList()) {
                try {
                    SnapshotStore store = provider.get();
                    stores.putIfAbsent(store.name(), store);
                } catch (java.util.ServiceConfigurationError | LinkageError unavailable) {
                    // e.g. a store whose library is missing: the other stores stay usable
                }
            }
        }
        return stores;
    }
}
