/*
 * Copyright 2026 Crown Copyright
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

package stroom.pathways.client.view;

/**
 * A duration in nanoseconds as a number and a unit, and back.
 */
final class DurationText {

    static final String[] UNITS = {"s", "ms", "µs", "ns"};
    private static final long[] NANOS = {1_000_000_000L, 1_000_000L, 1_000L, 1L};

    private DurationText() {
    }

    /**
     * @return the duration in nanoseconds, or null where the text is empty or is not a number of zero
     * or more. An unknown unit is read as nanoseconds.
     */
    static Long parse(final String text, final String unit) {
        final String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        final double value;
        try {
            value = Double.parseDouble(trimmed);
        } catch (final NumberFormatException e) {
            return null;
        }
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0) {
            return null;
        }
        return Math.round(value * NANOS[indexOf(unit)]);
    }

    /**
     * @return the largest unit the duration is at least one of, or nanoseconds where it is less than
     * one of any.
     */
    static String unitOf(final long nanos) {
        int index = NANOS.length - 1;
        for (int i = 0; i < NANOS.length; i++) {
            if (nanos >= NANOS[i]) {
                index = i;
                break;
            }
        }
        return UNITS[index];
    }

    /**
     * @return the duration in the unit given, as an exact decimal so that reading it back gives the
     * same nanoseconds.
     */
    static String format(final long nanos, final String unit) {
        return decimal(nanos, NANOS[indexOf(unit)]);
    }

    // The whole units, then the remainder as decimal places with trailing zeros dropped.
    private static String decimal(final long nanos, final long perUnit) {
        final String whole = String.valueOf(nanos / perUnit);
        final long remainder = nanos % perUnit;
        if (remainder == 0) {
            return whole;
        }
        String fraction = String.valueOf(perUnit + remainder).substring(1);
        while (fraction.endsWith("0")) {
            fraction = fraction.substring(0, fraction.length() - 1);
        }
        return whole + "." + fraction;
    }

    private static int indexOf(final String name) {
        for (int i = 0; i < UNITS.length; i++) {
            if (UNITS[i].equals(name)) {
                return i;
            }
        }
        return NANOS.length - 1;
    }
}
