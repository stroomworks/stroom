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

package stroom.widget.util.client;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TestDoubleSelectTester {

    private final DoubleSelectTester tester = new DoubleSelectTester();

    @Test
    void sameRowWithinPeriodIsDouble() {
        assertThat(tester.test("A", 1000)).isFalse();
        assertThat(tester.test("A", 1300)).isTrue();
    }

    @Test
    void sameRowAtPeriodIsNotDouble() {
        assertThat(tester.test("A", 1000)).isFalse();
        assertThat(tester.test("A", 1500)).isFalse();
    }

    @Test
    void sameRowAfterPeriodIsNotDouble() {
        assertThat(tester.test("A", 1000)).isFalse();
        assertThat(tester.test("A", 1900)).isFalse();
        assertThat(tester.test("A", 2000)).isTrue();
    }

    @Test
    void differentRowsNeverDouble() {
        assertThat(tester.test("A", 1000)).isFalse();
        assertThat(tester.test("B", 1100)).isFalse();
    }

    @Test
    void equalButNotSameObjectIsDouble() {
        final String first = new String("A");
        final String second = new String("A");
        assertThat(first).isNotSameAs(second);

        assertThat(tester.test(first, 1000)).isFalse();
        assertThat(tester.test(second, 1100)).isTrue();
    }

    @Test
    void threeQuickClicksAreOneDouble() {
        assertThat(tester.test("A", 0)).isFalse();
        assertThat(tester.test("A", 100)).isTrue();
        assertThat(tester.test("A", 200)).isFalse();
    }

    @Test
    void fourQuickClicksAreTwoDoubles() {
        assertThat(tester.test("A", 0)).isFalse();
        assertThat(tester.test("A", 100)).isTrue();
        assertThat(tester.test("A", 200)).isFalse();
        assertThat(tester.test("A", 300)).isTrue();
    }

    @Test
    void nullAfterNullWithinPeriodIsDouble() {
        assertThat(tester.test(null, 1000)).isFalse();
        assertThat(tester.test(null, 1100)).isTrue();
    }

    @Test
    void nullAfterRowIsNotDouble() {
        assertThat(tester.test("A", 1000)).isFalse();
        assertThat(tester.test(null, 1100)).isFalse();
    }
}
