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

package stroom.learningflow.client.component;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TestBuiltRule {

    private static final String USER = "EventDetail/Authenticate/User/Id";
    private static final String BRANCH = "EventDetail/Authenticate";

    @Test
    void eachTestIsWrittenAsXPathFromTheRecord() {
        assertThat(new BuiltRule("", USER, RuleTest.HAS_TEXT, null).xpath())
                .isEqualTo(USER + "[normalize-space(.) != '']");
        assertThat(new BuiltRule(null, USER, RuleTest.IS_EMPTY, "ignored").xpath())
                .isEqualTo("not(" + USER + "[normalize-space(.) != ''])");
        assertThat(new BuiltRule("", "EventDetail/Authenticate/Action", RuleTest.EQUALS, "Logon").xpath())
                .isEqualTo("EventDetail/Authenticate/Action = 'Logon'");
        assertThat(new BuiltRule("", "EventSource/Device/IPAddress", RuleTest.MATCHES, "^10\\.").xpath())
                .isEqualTo("EventSource/Device/IPAddress[matches(., '^10\\.')]");
    }

    @Test
    void aRuleForSomeRecordsHoldsForTheRest() {
        assertThat(new BuiltRule(" " + BRANCH + " ", USER, RuleTest.HAS_TEXT, null).xpath())
                .isEqualTo("not(" + BRANCH + ") or " + USER + "[normalize-space(.) != '']");
    }

    @Test
    void aQuoteInAValueIsDoubled() {
        assertThat(new BuiltRule("", "Data/@Value", RuleTest.EQUALS, "it's").xpath())
                .isEqualTo("Data/@Value = 'it''s'");
    }

    @Test
    void whatItWritesItReadsBack() {
        final BuiltRule[] rules = {
                new BuiltRule("", USER, RuleTest.HAS_TEXT, ""),
                new BuiltRule(BRANCH, USER, RuleTest.IS_EMPTY, ""),
                new BuiltRule(BRANCH, "EventDetail/Authenticate/Action", RuleTest.EQUALS, "Log'on"),
                new BuiltRule("", "Data/@Value", RuleTest.MATCHES, "^(a|b)$ = 'x'"),
                new BuiltRule("", "Data/@Value", RuleTest.EQUALS, ""),
        };
        for (final BuiltRule rule : rules) {
            assertThat(BuiltRule.parse(rule.xpath())).contains(rule);
        }
    }

    @Test
    void xpathItDidNotWriteIsWrittenByHand() {
        assertThat(BuiltRule.parse(null)).isEmpty();
        assertThat(BuiltRule.parse(" ")).isEmpty();
        assertThat(BuiltRule.parse("not(EventDetail/Authenticate) or EventDetail/Authenticate/User/Id != ''"))
                .isEmpty();
        assertThat(BuiltRule.parse("count(Data) > 2")).isEmpty();
        assertThat(BuiltRule.parse("Data[@Name = 'x']/@Value = 'y'")).isEmpty();
        assertThat(BuiltRule.parse("Action = 'Log'on'")).isEmpty();
        assertThat(BuiltRule.parse("/Event/User[normalize-space(.) != '']")).isEmpty();
    }

    @Test
    void aRuleDescribesItselfForWhenItHasNoName() {
        assertThat(new BuiltRule(BRANCH, USER, RuleTest.HAS_TEXT, null).describe())
                .isEqualTo(USER + " must have text where there is " + BRANCH);
        assertThat(new BuiltRule("", "EventDetail/Authenticate/Action", RuleTest.EQUALS, "Logon").describe())
                .isEqualTo("EventDetail/Authenticate/Action must equal Logon");
    }
}
