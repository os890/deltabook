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
import jakarta.persistence.ManyToOne;

import org.os890.deltabook.api.Reported;

/** Broken attribute declarations. */
@Entity
@Reported(group = Marks.Same.class)
public class Alpha {

    @Id
    Long id;

    @Reported(addPrefix = true)
    String a;

    @Reported(follow = true)
    String b;

    @Reported(group = Marks.Same.class)
    String c;

    @Reported(group = Marks.Unknown.class)
    String d;

    @Reported
    @Reported(name = "x")
    String e;

    @Reported(useAsMultiColumn = true)
    String g;

    @Reported(name = "h", follow = true)
    @ManyToOne
    Gamma h;

    @Reported(follow = true, group = Marks.Unknown.class)
    @ManyToOne
    Beta beta;
}
