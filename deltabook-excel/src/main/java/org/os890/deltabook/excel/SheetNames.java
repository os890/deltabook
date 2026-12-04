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
package org.os890.deltabook.excel;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.apache.poi.ss.util.WorkbookUtil;

/**
 * The sheet names of one workbook: at most 31 characters, unique (ignoring case), the entity name where possible;
 * {@value #CONTENTS} is reserved for the contents sheet.
 */
final class SheetNames {

    static final int MAX_LENGTH = 31;

    /** Name of the first sheet that lists the entity sheets. */
    static final String CONTENTS = "contents";

    private final Set<String> used = new HashSet<>(Set.of(CONTENTS));

    /**
     * A unique sheet name for the entity: the name made a valid sheet name ({@code []:*?/}, the backslash and a leading
     * or trailing apostrophe become {@code -}), cut to 31 characters, with a {@code ~n} suffix if needed.
     */
    String forEntity(String entity) {
        String safe = WorkbookUtil.createSafeSheetName(entity, '-');
        String candidate = safe;
        int counter = 1;
        while (!used.add(candidate.toLowerCase(Locale.ROOT))) {
            String suffix = "~" + counter++;
            candidate = safe.substring(0, Math.min(safe.length(), MAX_LENGTH - suffix.length())) + suffix;
        }
        return candidate;
    }
}
