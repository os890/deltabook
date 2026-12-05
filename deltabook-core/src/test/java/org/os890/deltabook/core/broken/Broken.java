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
package org.os890.deltabook.core.broken;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

import org.os890.deltabook.api.ReportKey;
import org.os890.deltabook.api.Reported;
import org.os890.deltabook.core.model.Money;

@Entity
@Reported
public class Broken {

    @Id
    Long id;

    @Reported(converter = Money.class)
    String text;

    @Reported(name = "Label")
    String label;

    @Reported(converter = NoConstructor.class)
    String other;

    @Reported(converter = Money.class)
    BigDecimal fine;

    @Reported(order = 5)
    String first;

    @Reported(order = 5)
    String second;

    @Reported
    @ElementCollection
    @CollectionTable(name = "broken_label")
    Map<String, String> labels = new HashMap<>();

    @ReportKey
    @Reported
    @ElementCollection
    @CollectionTable(name = "broken_code")
    Set<String> codes = new HashSet<>();

    @Reported
    @Embedded
    BrokenPlace place;
}
