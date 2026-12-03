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

package stroom.learningflow.mapping;

import stroom.learningflow.mapping.MappingExpressions.Reading;
import stroom.learningflow.mapping.MappingExpressions.Use;
import stroom.learningflow.transformation.AiXsltAllowList;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TestMappingExpressions {

    @Test
    void anOrdinaryValueIsAllowedAndItsVariablesAreFound() {
        final Reading reading = value("concat($action, '_', upper-case(normalize-space(data[@name='result']/@value)))");

        assertThat(reading.problems()).isEmpty();
        assertThat(reading.variables()).containsExactly("action");
    }

    @Test
    void aComparisonInAPredicateSaysWhichFieldToReadAndIsNotADecision() {
        assertThat(value("data[@name='action']/@value").problems()).isEmpty();
        assertThat(value("(user/name, user/@name)[normalize-space()][1]").problems()).isEmpty();
        assertThat(value("$attrs[string[@key='key'] = 'service.name']/map[@key='value']/*").problems()).isEmpty();
    }

    @Test
    void stroomAndSchemaFunctionsOnTheListAreAllowed() {
        assertThat(value("stroom:meta('System')").problems()).isEmpty();
        assertThat(value("xs:integer($ns) idiv 1000000").problems()).isEmpty();
    }

    @Test
    void anAncestorIsReadable() {
        assertThat(value("ancestor::batch/@timeZone").problems()).isEmpty();
    }

    @Test
    void anIfInAValueIsADecisionThatBelongsInATable() {
        assertThat(value("if ($action = 'LOGON') then 'Logon' else 'Logon'").problems())
                .singleElement().asString()
                .contains("\"if … then … else\"")
                .contains("Put the decision in a table");
    }

    @Test
    void aComparisonWithAStringInAValueIsADecision() {
        assertThat(value("@outcome = 'success'").problems()).singleElement().asString()
                .contains("a comparison with a string");
        assertThat(value("'GRANTED' eq $result").problems()).hasSize(1);
    }

    @Test
    void aStringTestWithALiteralInAValueIsADecision() {
        assertThat(value("contains($rule, 'DROP')").problems()).singleElement().asString()
                .contains("contains() with a string");
        assertThat(value("matches($host, '^[0-9.]+$')").problems()).hasSize(1);
    }

    @Test
    void aStringTestOnTwoValuesIsNotADecision() {
        assertThat(value("contains($message, $user)").problems()).isEmpty();
    }

    @Test
    void aComparisonWithANumberIsARuleNotADecision() {
        assertThat(value("number(data[@name='status']/@value) lt 400").problems()).isEmpty();
    }

    @Test
    void someAndEveryAreDecisions() {
        assertThat(value("some $v in data/@value satisfies $v").problems()).singleElement().asString()
                .contains("\"some\" or \"every\"");
    }

    @Test
    void aTestMayCompareWithAStringAndChoose() {
        assertThat(MappingExpressions.read("$ip != '' and @outcome = 'success'", "records:2", Use.TEST,
                AiXsltAllowList.hardCoded()).problems()).isEmpty();
        assertThat(MappingExpressions.read("if ($a) then true() else false()", "records:2", Use.TEST,
                AiXsltAllowList.hardCoded()).problems()).isEmpty();
    }

    @Test
    void theNeighbouringRecordsCannotBeRead() {
        assertThat(value("following-sibling::data[@name='who'][1]/@value").problems()).singleElement().asString()
                .contains("following-sibling axis")
                .contains("the parser should split them");
        assertThat(value("preceding::record[1]").problems()).hasSize(1);
    }

    @Test
    void aFunctionOffTheListIsRefusedWithItsReason() {
        assertThat(value("unparsed-text('file:///etc/passwd')").problems()).singleElement().asString()
                .startsWith("unparsed-text() may not be used")
                .contains("reads files from the node");
        assertThat(value("stroom:lookup('MAP', $user)").problems()).singleElement().asString()
                .startsWith("stroom:lookup() may not be used");
    }

    @Test
    void aDecisionInsideAFunctionsArgumentIsFound() {
        assertThat(value("concat('x', if ($a = 'b') then 'c' else 'd')").problems()).isNotEmpty();
    }

    @Test
    void aVariableTheExpressionDeclaresItselfIsNotOneItRefersTo() {
        assertThat(value("string-join(for $d in data return string($d/@value), ' ')").variables()).isEmpty();
        assertThat(value("let $x := $user return upper-case($x)").variables()).containsExactly("user");
    }

    @Test
    void xsltIsRefusedSayingToWriteXPath() {
        assertThat(value("<xsl:value-of select=\"$user\"/>").problems()).singleElement().asString()
                .startsWith("This is XSLT, not XPath");
    }

    @Test
    void anXmlReferenceIsRefusedSayingHowToWriteTheCharacter() {
        // LF18D: the model unquoted a CSV note with &quot; for its quotes, and was told the replace() wrote
        // "a word of its own", so it gave up unquoting altogether
        final String unquote = "replace(replace(string(data[@name='note']/@value), '^&quot;(.*)&quot;$', '$1', "
                               + "'s'), '&quot;&quot;', '&quot;')";
        assertThat(value(unquote).problems()).singleElement().asString()
                .startsWith("This holds the XML reference &quot;")
                .contains("write a double quote as \\\"")
                .doesNotContain("word of its own");
        assertThat(value("concat($a, '&#34;')").problems()).singleElement().asString()
                .contains("&#34;");
    }

    @Test
    void theSameUnquotingWrittenWithQuotesIsAllowed() {
        final String unquote = "replace(replace(string(data[@name='note']/@value), '^\"(.*)\"$', '$1', 's'), "
                               + "'\"\"', '\"')";
        assertThat(value(unquote).problems()).isEmpty();
    }

    @Test
    void xpathThatCannotBeReadIsRefused() {
        assertThat(value("data[@name='action'").problems()).singleElement().asString()
                .startsWith("This is not XPath that can be read");
    }

    @Test
    void aFunctionReferenceAndAnInlineFunctionAreRefused() {
        assertThat(value("upper-case#1").problems()).singleElement().asString()
                .contains("refer to a function by name and arity");
        assertThat(value("function($x) { $x }").problems()).singleElement().asString()
                .contains("may not declare a function");
    }

    @Test
    void aPredicateOnALiteralChoosesAValueAndIsADecision() {
        assertThat(value("('Logon'[$event = 'CONNECT'], 'Logoff')[1]").problems()).isNotEmpty();
        assertThat(value("('Logon'[$event = 'CONNECT'], 'Logoff'[$event = 'X'])[1]").problems()).isNotEmpty();
    }

    @Test
    void aPredicateOnASequenceOfFieldsSaysWhichToReadAndIsNotADecision() {
        assertThat(value("(data[@name='a'], data[@name='b'])[@value != ''][1]/@value").problems()).isEmpty();
    }

    @Test
    void aComparisonWithASequenceOfStringsIsADecision() {
        assertThat(value("string($event = ('CONNECT', 'X'))").problems()).singleElement().asString()
                .contains("a comparison with a string");
    }

    @Test
    void aReplaceOrTranslateThatWritesAWordIsADecision() {
        assertThat(value("replace(replace($event, '^CONNECT$', 'Logon'), '^(?!Logon).*$', 'Logoff')").problems())
                .isNotEmpty();
        assertThat(value("translate($code, 'SF', 'YN')").problems()).isNotEmpty();
        assertThat(value("index-of(('LOGON', 'LOGOFF'), $action)").problems()).isNotEmpty();
    }

    @Test
    void aReplaceThatOnlyRearrangesOrRemovesIsNotADecision() {
        assertThat(value("replace(replace($note, '^\"(.*)\"$', '$1', 's'), '\"\"', '\"')").problems()).isEmpty();
        assertThat(value("translate($v, '\"', '')").problems()).isEmpty();
    }

    @Test
    void aPredicateOnNodesHeldByAVariableStillSaysWhichNodeToRead() {
        assertThat(value("$attrs[string[@key='key'] = 'service.name']").problems()).isEmpty();
    }

    @Test
    void aValueMayNotReadADateBecauseStroomReadsTheTime() {
        assertThat(value("stroom:format-date($time, 'yyyyMMddHHmmss')").problems()).singleElement().asString()
                .startsWith("stroom:format-date() reads a date or time")
                .contains("\"time\"");
        assertThat(value("format-dateTime(current-dateTime(), '[Y]')").problems()).isNotEmpty();
        assertThat(value("xs:dateTime($time)").problems()).isNotEmpty();
        assertThat(value("$time cast as xs:date").problems()).singleElement().asString()
                .startsWith("A cast to a date or time type");
    }

    @Test
    void aTestMayStillCompareDates() {
        assertThat(MappingExpressions.read("xs:date($a) lt xs:date($b)", "records:2", Use.TEST,
                AiXsltAllowList.hardCoded()).problems()).isEmpty();
    }

    @Test
    void theTimeMaySelectAndJoinItsParts() {
        assertThat(time("data[@name='time']/@value").problems()).isEmpty();
        assertThat(time("(data[@name='date']/@value, data[@name='time']/@value)").problems()).isEmpty();
        assertThat(time("concat(data[@name='date']/@value, ' ', data[@name='time']/@value)").problems())
                .isEmpty();
        assertThat(time("(data[@name='a']/@value, data[@name='b']/@value)[normalize-space()][1]").problems())
                .isEmpty();
        assertThat(time("substring-before($line, ' |')").problems()).isEmpty();
        // A field whose name holds digits is named, not written
        assertThat(time("data[@name='c1']/@value").problems()).isEmpty();
        assertThat(time("concat(data[@name='date2']/@value, ' ', data[@name='time2']/@value)").problems())
                .isEmpty();
    }

    @Test
    void theTimeMayNotBeChangedSoTheYearIsNeverTheModelsToDecide() {
        assertThat(time("concat('20', data[@name='yy']/@value)").problems()).singleElement().asString()
                .contains("may not write digits of its own (\"20\")")
                .contains("reads a two-digit year itself");
        assertThat(time("substring(data[@name='time']/@value, 1, 19)").problems()).singleElement().asString()
                .startsWith("substring() could change the time");
        assertThat(time("replace($time, '/', '-')").problems()).isNotEmpty();
        assertThat(time("data[@name='epoch']/@value * 1000").problems()).singleElement().asString()
                .contains("may not do arithmetic");
        assertThat(time("stroom:format-date($t, 'yyyy')").problems()).isNotEmpty();
    }

    @Test
    void theTimeMayNotDecideEither() {
        assertThat(time("if ($a = 'x') then $b else $c").problems()).isNotEmpty();
    }

    private static Reading time(final String expression) {
        return MappingExpressions.read(expression, "records:2", Use.TIME, AiXsltAllowList.hardCoded());
    }

    private static Reading value(final String expression) {
        return MappingExpressions.read(expression, "records:2", Use.VALUE, AiXsltAllowList.hardCoded());
    }
}
