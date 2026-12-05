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

/**
 * An optional second header row of the diff reports: per entity and column a tag (e.g. the column's name in an import
 * format), empty when there is none. Without column tags, the diff reports have one header row (in Markdown: a first
 * row of the tables, in italics).
 */
@FunctionalInterface
public interface ColumnTags {

    /** The tag of the entity's column, empty when there is none. */
    String tagOf(String entity, String column);
}
