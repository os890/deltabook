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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * An error the business code reports (one line of the errors report). Built fluently:
 *
 * <pre>{@code
 * ReportError.of("price must be positive").on("Book", 4711).at("price").with("line", 12)
 * }</pre>
 *
 * @param message what is wrong (required)
 * @param entity the entity concerned, or {@code null}
 * @param key the key of the entry concerned (canonical text), or {@code null}
 * @param field the attribute concerned, or {@code null}
 * @param details further columns of the errors report (name → canonical text), in insertion order
 */
public record ReportError(String message, String entity, String key, String field, Map<String, String> details) {

    public ReportError {
        Objects.requireNonNull(message, "message");
        details = Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }

    /** An error with only a message. */
    public static ReportError of(String message) {
        return new ReportError(message, null, null, null, Map.of());
    }

    /** The same error, concerning the entry with the given key ({@code null} for none) of the entity. */
    public ReportError on(String entity, Object key) {
        return new ReportError(message, entity, key == null ? null : CanonicalValues.of(key), field, details);
    }

    /** The same error, concerning the given attribute. */
    public ReportError at(String field) {
        return new ReportError(message, entity, key, field, details);
    }

    /** The same error with one more detail column (a detail of the same name is replaced). */
    public ReportError with(String name, Object value) {
        Objects.requireNonNull(name, "name");
        Map<String, String> more = new LinkedHashMap<>(details);
        more.put(name, CanonicalValues.of(value));
        return new ReportError(message, entity, key, field, more);
    }
}
