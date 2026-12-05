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

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MainTest {

    @Test
    void theThreeImportsWriteTheirReports(@TempDir Path directory) {
        List<Path> files = Main.run(directory);

        assertThat(files)
                .extracting(file -> file.getFileName().toString())
                .containsExactly(
                        "1-initial-added.xlsx",
                        "1-initial-overview.xlsx",
                        "2-changes-added.xlsx",
                        "2-changes-updated.xlsx",
                        "2-changes-removed.xlsx",
                        "2-changes-overview.xlsx",
                        "3-invalid-errors.xlsx",
                        "3-invalid-overview.xlsx");
        assertThat(files).allSatisfy(file -> assertThat(file).isRegularFile().isNotEmptyFile());
    }
}
