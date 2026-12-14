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

package stroom.learningflow.learning;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests reading the chain question's reply, and where a chain may put its parser.
class TestChainReply {

    private static final Set<String> ALLOWED = Set.of("DSParser", "JSONParser", "XMLFragmentParser", "XSLTFilter");
    private static final Predicate<String> PARSER = type -> type.endsWith("Parser");

    @Test
    void aChainIsReadWhateverSeparatesItsElements() {
        assertThat(ChainReply.chain("DSParser -> XSLTFilter", ALLOWED)).contains(List.of("DSParser", "XSLTFilter"));
        assertThat(ChainReply.chain("JSONParser, XSLTFilter", ALLOWED)).contains(List.of("JSONParser", "XSLTFilter"));
        assertThat(ChainReply.chain("XSLTFilter", ALLOWED)).contains(List.of("XSLTFilter"));
    }

    @Test
    void aReplyNamingAnElementNotAllowedOrNothingIsRefused() {
        assertThat(ChainReply.chain("XMLParser -> XSLTFilter", ALLOWED)).isEmpty();
        assertThat(ChainReply.chain("  ", ALLOWED)).isEmpty();
        assertThat(ChainReply.chain(null, ALLOWED)).isEmpty();
    }

    @Test
    void aParserMayComeOnlyFirst() {
        assertThat(ChainReply.misplacedParser(List.of("DSParser", "XSLTFilter"), PARSER)).isEmpty();
        assertThat(ChainReply.misplacedParser(List.of("JSONParser", "XSLTFilter"), PARSER)).isEmpty();
        assertThat(ChainReply.misplacedParser(List.of("XSLTFilter"), PARSER)).isEmpty();
        assertThat(ChainReply.misplacedParser(List.of("XSLTFilter", "XSLTFilter"), PARSER)).isEmpty();
    }

    @Test
    void aSecondParserIsRefusedAndTheModelToldWhatReadsJson() {
        assertThat(ChainReply.misplacedParser(List.of("DSParser", "JSONParser", "XSLTFilter"), PARSER))
                .hasValueSatisfying(reason -> assertThat(reason)
                        .contains("puts JSONParser after DSParser")
                        .contains("A chain has at most one parser, and it comes first")
                        .contains("is read by JSONParser alone"));
    }

    @Test
    void aParserAfterATransformIsRefused() {
        assertThat(ChainReply.misplacedParser(List.of("XSLTFilter", "DSParser"), PARSER))
                .hasValueSatisfying(reason -> assertThat(reason).contains("puts DSParser after XSLTFilter"));
    }
}
