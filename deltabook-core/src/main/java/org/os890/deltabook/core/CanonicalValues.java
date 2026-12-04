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

import org.os890.deltabook.api.DefaultReportConverter;

/**
 * The canonical text of a value outside of the snapshots (keys and details of {@link ReportError}s): {@code null} is
 * empty, every other value the text of {@link DefaultReportConverter#text}.
 */
public final class CanonicalValues {

    private CanonicalValues() {}

    /** Empty for {@code null}, otherwise {@link DefaultReportConverter#text}. */
    public static String of(Object value) {
        return value == null ? "" : DefaultReportConverter.text(value);
    }
}
