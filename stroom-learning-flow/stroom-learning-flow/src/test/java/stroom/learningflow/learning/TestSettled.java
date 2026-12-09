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

import stroom.learningflow.shared.LearnedUnknown;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests what a walk settled, for a later round to start from.
class TestSettled {

    private static final String PARSER = "<dataSplitter/>";
    private static final String STYLESHEET = "<xsl:stylesheet/>";

    @Test
    void aLaterRoundStartsAtTheTransformUnlessTheParserIsReopened() {
        final Settled settled = settled(new String[]{PARSER, STYLESHEET});

        assertThat(settled.entry()).isEqualTo(2);
        assertThat(settled.reopeningTheParser().entry()).isEqualTo(1);
        assertThat(settled.previous()).containsExactly(PARSER, STYLESHEET);
    }

    @Test
    void aChainWithoutAParserHasNoneToReopen() {
        final Settled settled = Settled.of(List.of("XSLTFilter"), InputKind.XML, null, null, List.of(),
                new LearnedStep[1], new String[]{STYLESHEET}, -1, 1);

        assertThat(settled.reopeningTheParser().entry()).isEqualTo(1);
    }

    @Test
    void whatTheExhaustionStepWroteIsNotShownToImproveOn() {
        final String admitting = "<xsl:stylesheet>" + LearnedUnknown.markup("logoff") + "</xsl:stylesheet>";

        assertThat(settled(new String[]{PARSER, admitting}).previous()).containsExactly(PARSER, null);
    }

    @Test
    void aWalkThatConfiguredNoTransformSettlesNothing() {
        assertThat(Settled.of(List.of("DSParser"), InputKind.TEXT, null, null, List.of(), new LearnedStep[1],
                new String[]{PARSER}, 1, -1)).isNull();
    }

    private static Settled settled(final String[] previous) {
        return Settled.of(List.of("DSParser", "XSLTFilter"), InputKind.TEXT, null, null, List.of(),
                new LearnedStep[2], previous, 1, 2);
    }
}
