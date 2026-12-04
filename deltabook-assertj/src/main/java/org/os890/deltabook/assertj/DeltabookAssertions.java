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
package org.os890.deltabook.assertj;

import org.assertj.core.api.Assertions;

import org.os890.deltabook.cdi.ChangeReport;
import org.os890.deltabook.core.EntityDiff;
import org.os890.deltabook.core.SnapshotDiff;

/** The entry point: AssertJ's assertions and the ones of deltabook. */
public class DeltabookAssertions extends Assertions {

    protected DeltabookAssertions() {}

    /** Assertions of a change report. */
    public static ChangeReportAssert assertThat(ChangeReport actual) {
        return new ChangeReportAssert(actual);
    }

    /** Assertions of a diff. */
    public static SnapshotDiffAssert assertThat(SnapshotDiff actual) {
        return new SnapshotDiffAssert(actual);
    }

    /** Assertions of the diff of one entity. */
    public static EntityDiffAssert assertThat(EntityDiff actual) {
        return new EntityDiffAssert(actual);
    }
}
