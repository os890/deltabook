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
package org.os890.deltabook.demo.catalog;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.control.ActivateRequestContext;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.os890.deltabook.cdi.ChangeCapture;
import org.os890.deltabook.cdi.ChangeReporting;
import org.os890.deltabook.core.ReportError;
import org.os890.deltabook.demo.infra.InTransaction;

/**
 * The business flow: a delivered price list replaces the catalog. The changes are captured around the business logic;
 * the reports are written after the commit by {@link org.os890.deltabook.demo.ReportFiles}.
 */
@ApplicationScoped
public class CatalogImport {

    @Inject
    EntityManager entityManager;

    @Inject
    ChangeReporting reporting;

    @ActivateRequestContext
    @InTransaction
    public void run(String name, List<ProductLine> lines) {
        try (ChangeCapture capture = reporting.capture(name)) {
            Map<String, Category> categories = new HashMap<>();
            entityManager
                    .createQuery("select c from Category c", Category.class)
                    .getResultList()
                    .forEach(category -> categories.put(category.getCode(), category));
            Instant now = Instant.now();
            int line = 0;
            for (ProductLine delivered : lines) {
                line++;
                if (delivered.price().signum() < 0) {
                    capture.addError(ReportError.of("the price must not be negative")
                            .on("Product", delivered.sku())
                            .at("price")
                            .with("line", line)
                            .with("delivered", delivered.price()));
                    continue;
                }
                if (delivered.name() == null || delivered.name().isBlank()) {
                    capture.addError(ReportError.of("the name is missing")
                            .on("Product", delivered.sku())
                            .at("name")
                            .with("line", line));
                    continue;
                }
                Category category = categories.computeIfAbsent(delivered.category(), code -> {
                    Category created = new Category(code);
                    entityManager.persist(created);
                    return created;
                });
                Product product = entityManager
                        .createQuery("select p from Product p where p.sku = :sku", Product.class)
                        .setParameter("sku", delivered.sku())
                        .getResultStream()
                        .findFirst()
                        .orElseGet(() -> {
                            Product created = new Product(delivered.sku());
                            entityManager.persist(created);
                            return created;
                        });
                product.update(delivered.name(), delivered.price(), category, now);
            }
            Set<String> skus = lines.stream().map(ProductLine::sku).collect(Collectors.toSet());
            entityManager
                    .createQuery("select p from Product p", Product.class)
                    .getResultList()
                    .stream()
                    .filter(product -> !skus.contains(product.getSku()))
                    .forEach(entityManager::remove);
            if (capture.hasErrors()) {
                // the transaction is rolled back; the errors report is written all the same
                throw new CatalogImportException(name, capture.errors().size());
            }
        }
    }
}
