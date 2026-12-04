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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.TreeSet;

import org.junit.jupiter.api.Test;

class KeyTest {

    @Test
    void numbersSortNumericallyAndBeforeText() {
        TreeSet<Key> keys = new TreeSet<>(List.of(
                Key.of("10"), Key.of("9"), Key.of("-3"), Key.of("b"), Key.of("A"), Key.of("2.5"), Key.of("1e5")));
        assertThat(keys).extracting(Key::toString).containsExactly("-3", "2.5", "9", "10", "1e5", "A", "b");
    }

    @Test
    void compositeKeysSortPartByPart() {
        TreeSet<Key> keys = new TreeSet<>(List.of(Key.of("2", "a"), Key.of("10", "a"), Key.of("2", "B"), Key.of("2")));
        assertThat(keys).extracting(Key::toString).containsExactly("2", "2|B", "2|a", "10|a");
    }

    @Test
    void orderIsConsistentWithEquals() {
        assertThat(Key.of("1").compareTo(Key.of("1.0"))).isNotZero();
        assertThat(Key.of("1", "x")).isEqualTo(Key.of(List.of("1", "x"))).hasSameHashCodeAs(Key.of("1", "x"));
    }

    @Test
    void aKeyHasParts() {
        assertThatThrownBy(() -> Key.of(List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
