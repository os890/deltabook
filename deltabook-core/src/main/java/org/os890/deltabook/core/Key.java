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

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * The key of an entry in a snapshot: the canonical values of its key columns. Keys sort part by part, numerically where
 * both parts are plain numbers (so {@code 9} comes before {@code 10}), as text otherwise; numbers come before text.
 */
public final class Key implements Comparable<Key> {

    private final List<String> parts;

    private final BigDecimal[] numbers;

    private Key(List<String> parts) {
        this.parts = List.copyOf(parts);
        this.numbers = new BigDecimal[this.parts.size()];
        for (int i = 0; i < numbers.length; i++) {
            numbers[i] = number(this.parts.get(i));
        }
    }

    /** The key of the given canonical values. */
    public static Key of(List<String> parts) {
        if (parts.isEmpty()) {
            throw new IllegalArgumentException("a key needs at least one part");
        }
        return new Key(parts);
    }

    /** The key of the given canonical values. */
    public static Key of(String... parts) {
        return of(List.of(parts));
    }

    /** The canonical values of the key columns. */
    public List<String> parts() {
        return parts;
    }

    @Override
    public int compareTo(Key other) {
        int common = Math.min(parts.size(), other.parts.size());
        for (int i = 0; i < common; i++) {
            BigDecimal mine = numbers[i];
            BigDecimal theirs = other.numbers[i];
            int result;
            if (mine != null && theirs != null) {
                result = mine.compareTo(theirs);
                if (result == 0) {
                    // consistent with equals: 1 and 1.0 are different texts
                    result = parts.get(i).compareTo(other.parts.get(i));
                }
            } else if (mine != null) {
                result = -1;
            } else if (theirs != null) {
                result = 1;
            } else {
                result = parts.get(i).compareTo(other.parts.get(i));
            }
            if (result != 0) {
                return result;
            }
        }
        return Integer.compare(parts.size(), other.parts.size());
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Key key && parts.equals(key.parts);
    }

    @Override
    public int hashCode() {
        return Objects.hash(parts);
    }

    /** The parts joined by {@code |}. */
    @Override
    public String toString() {
        return String.join("|", parts);
    }

    /** The number of a plain decimal text ({@code -12}, {@code 3.5}), otherwise {@code null}. */
    private static BigDecimal number(String text) {
        int length = text.length();
        if (length == 0 || length > 40) {
            return null;
        }
        int start = text.charAt(0) == '-' ? 1 : 0;
        boolean digits = false;
        boolean point = false;
        for (int i = start; i < length; i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                digits = true;
            } else if (c == '.' && !point && digits && i < length - 1) {
                point = true;
            } else {
                return null;
            }
        }
        return digits ? new BigDecimal(text) : null;
    }
}
