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
package org.os890.deltabook.render;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

/** Finds the report renderers: the given ones (e.g. CDI beans) first, then the {@link ServiceLoader}'s. */
public final class ReportRenderers {

    /** The format by default. */
    public static final String DEFAULT = "excel";

    private ReportRenderers() {}

    /**
     * The renderer of the format.
     *
     * @throws IllegalArgumentException when there is none, with the formats there are
     */
    public static ReportRenderer named(String name, Iterable<? extends ReportRenderer> given) {
        Map<String, ReportRenderer> renderers = available(given);
        ReportRenderer renderer = renderers.get(name);
        if (renderer == null) {
            throw new IllegalArgumentException(
                    "no report format named '" + name + "' (deltabook.report.formats); there are "
                            + renderers.keySet() + ". The built-in formats are modules of their own: deltabook-excel"
                            + " (excel), deltabook-json (json), deltabook-markdown (markdown, summary), or all in"
                            + " deltabook-all");
        }
        return renderer;
    }

    /** Every renderer by its name: a given one wins over a {@link ServiceLoader} one of the same name. */
    public static Map<String, ReportRenderer> available(Iterable<? extends ReportRenderer> given) {
        Map<String, ReportRenderer> renderers = new LinkedHashMap<>();
        given.forEach(renderer -> renderers.putIfAbsent(renderer.name(), renderer));
        List<ClassLoader> loaders = new ArrayList<>();
        if (Thread.currentThread().getContextClassLoader() != null) {
            loaders.add(Thread.currentThread().getContextClassLoader());
        }
        loaders.add(ReportRenderers.class.getClassLoader());
        for (ClassLoader loader : loaders) {
            for (ServiceLoader.Provider<ReportRenderer> provider :
                    ServiceLoader.load(ReportRenderer.class, loader).stream().toList()) {
                try {
                    ReportRenderer renderer = provider.get();
                    renderers.putIfAbsent(renderer.name(), renderer);
                } catch (java.util.ServiceConfigurationError | LinkageError unavailable) {
                    // e.g. a format whose library is missing: the other formats stay usable
                }
            }
        }
        return renderers;
    }
}
