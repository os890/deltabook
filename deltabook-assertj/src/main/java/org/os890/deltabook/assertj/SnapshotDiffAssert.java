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

import org.assertj.core.api.AbstractAssert;

import org.os890.deltabook.core.EntityDiff;
import org.os890.deltabook.core.SnapshotDiff;

/** Assertions of a {@link SnapshotDiff}. */
public class SnapshotDiffAssert extends AbstractAssert<SnapshotDiffAssert, SnapshotDiff> {

    public SnapshotDiffAssert(SnapshotDiff actual) {
        super(actual, SnapshotDiffAssert.class);
    }

    /** Nothing changed. */
    public SnapshotDiffAssert hasNoChanges() {
        isNotNull();
        if (!actual.isEmpty()) {
            failWithMessage("Expected no changes but there are:%n%s", actual.toText());
        }
        return this;
    }

    /** Something changed. */
    public SnapshotDiffAssert hasChanges() {
        isNotNull();
        if (actual.isEmpty()) {
            failWithMessage("Expected changes but there are none");
        }
        return this;
    }

    /**
     * The diff's {@link SnapshotDiff#toText() text} is the expected one (a golden text; a text block's indentation and
     * the surrounding blank lines do not count).
     */
    public SnapshotDiffAssert hasText(String expected) {
        isNotNull();
        String normalized = expected.replace("\r\n", "\n").stripIndent().strip();
        String text = actual.toText();
        if (!text.equals(normalized)) {
            failWithMessage("Expected the diff%n%s%n%nbut it was%n%s", normalized, text);
        }
        return this;
    }

    /** The entity has these numbers of added, updated and removed entries. */
    public SnapshotDiffAssert hasCounts(String entity, int added, int updated, int removed) {
        EntityDiff diff = entityDiff(entity);
        if (diff.added().size() != added || diff.updated().size() != updated || diff.removed().size() != removed) {
            failWithMessage("Expected %s to have %d added, %d updated and %d removed entries but it has %d, %d and %d",
                    entity, added, updated, removed, diff.added().size(), diff.updated().size(), diff.removed().size());
        }
        return this;
    }

    /** The diff of the entity (by its report name). */
    public EntityDiffAssert entity(String entity) {
        return new EntityDiffAssert(entityDiff(entity));
    }

    private EntityDiff entityDiff(String entity) {
        isNotNull();
        return actual.entity(entity).orElseGet(() -> {
            failWithMessage("Expected the diff to have the entity <%s> but it has %s",
                    entity, actual.entities().stream().map(EntityDiff::entity).toList());
            return null;
        });
    }
}
