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
package org.os890.deltabook.tests.broken;

import java.util.Map;
import java.util.UUID;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;

/**
 * Produces the factory of a persistence unit with an unsupported entity. Without a bean defining annotation, so it is
 * only a bean when a test adds it ({@code SeContainerInitializer.addBeanClasses}).
 */
public class BrokenPersistence {

    @Produces
    @ApplicationScoped
    @Broken
    EntityManagerFactory factory() {
        return Persistence.createEntityManagerFactory(
                "deltabook-broken",
                Map.of("jakarta.persistence.jdbc.url", "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1"));
    }

    void close(@Disposes @Broken EntityManagerFactory factory) {
        factory.close();
    }
}
