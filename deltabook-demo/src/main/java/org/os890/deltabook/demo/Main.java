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
package org.os890.deltabook.demo;

import java.nio.file.Path;
import java.util.List;
import jakarta.enterprise.inject.se.SeContainer;
import jakarta.enterprise.inject.se.SeContainerInitializer;

import org.os890.deltabook.demo.catalog.CatalogImport;
import org.os890.deltabook.demo.catalog.CatalogImportException;
import org.os890.deltabook.demo.catalog.ProductLine;

/**
 * Runs three imports of a price list: the first load (added), a changed list (added, updated, removed) and a list with
 * errors (rolled back, errors only). The reports are written to the directory given as the first argument.
 */
public final class Main {

    private Main() {}

    public static void main(String[] args) {
        Path directory = Path.of(args.length > 0 ? args[0] : "target/deltabook-reports");
        List<Path> files = run(directory);
        System.out.printf("%n%d reports in %s%n", files.size(), directory.toAbsolutePath());
    }

    /** Runs the imports; returns the written report files. */
    public static List<Path> run(Path directory) {
        try (SeContainer container = SeContainerInitializer.newInstance().initialize()) {
            System.out.println("CDI container: " + container.getBeanManager().getClass().getName());
            ReportFiles reports = container.select(ReportFiles.class).get();
            reports.directory(directory);
            CatalogImport catalogImport = container.select(CatalogImport.class).get();

            catalogImport.run(
                    "1-initial",
                    List.of(
                            ProductLine.of("A-100", "Apple", "0.50", "fruit"),
                            ProductLine.of("B-200", "Banana", "0.30", "fruit"),
                            ProductLine.of("C-300", "Carrot", "0.20", "vegetable")));
            catalogImport.run(
                    "2-changes",
                    List.of(
                            ProductLine.of("A-100", "Apple", "0.55", "fruit"),
                            ProductLine.of("C-300", "Carrot", "0.20", "vegetable"),
                            ProductLine.of("D-400", "Date", "2.10", "fruit")));
            try {
                catalogImport.run(
                        "3-invalid",
                        List.of(
                                ProductLine.of("A-100", "Apple", "-1", "fruit"),
                                ProductLine.of("E-500", "", "1.00", "fruit"),
                                ProductLine.of("F-600", "Fig", "3.00", "fruit")));
            } catch (CatalogImportException expected) {
                System.out.println("\n" + expected.getMessage());
            }
            return reports.written();
        }
    }
}
