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
package org.os890.deltabook.core.groupsbroken;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;

import org.os890.deltabook.api.Reported;

/** A group already used, follow on the class, and an attribute no path reaches. */
@Entity
@Reported(group = Marks.Same.class, follow = true)
public class Beta {

    @Id
    Long id;

    @Reported(group = Gamma.class)
    String f;
}
