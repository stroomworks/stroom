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

package stroom.pipeline.errorhandler;

import stroom.pipeline.LocationFactory;
import stroom.util.shared.DefaultLocation;
import stroom.util.shared.ElementId;
import stroom.util.shared.Location;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import net.sf.saxon.TransformerFactoryImpl;
import net.sf.saxon.trans.XPathException;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// Tests that the XSLT error listener puts the error code in front of Saxon's message, and can say that it
/// has already logged the exception Saxon then throws, so that the XSLT filter logs each failure once.
class TestErrorListenerAdaptor {

    private static final ElementId ELEMENT = new ElementId("xsltFilter");

    /// Two template rules of the same priority that the record matches, in a mode set to fail on that.
    private static final String TIED = """
            <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
              <xsl:mode on-multiple-match="fail"/>
              <xsl:template match="/"><out><xsl:apply-templates select="/a/b"/></out></xsl:template>
              <xsl:template match="/a/b[@kind = 'login']"><Login/></xsl:template>
              <xsl:template match="/a/b"><Skipped/></xsl:template>
            </xsl:stylesheet>""";
    private static final String INPUT = "<a><b kind=\"login\"/></a>";

    @Test
    void aFatalErrorIsLoggedWithItsCodeAndRecognisedWhenThrown() throws Exception {
        final LoggingErrorReceiver receiver = new LoggingErrorReceiver();
        final ErrorListenerAdaptor listener = new ErrorListenerAdaptor(ELEMENT, new Locations(), receiver);
        final Transformer transformer = new TransformerFactoryImpl()
                .newTemplates(new StreamSource(new StringReader(TIED)))
                .newTransformer();
        transformer.setErrorListener(listener);

        assertThatThrownBy(() -> transformer.transform(new StreamSource(new StringReader(INPUT)),
                new StreamResult(new StringWriter())))
                .isInstanceOf(XPathException.class)
                .satisfies(thrown -> assertThat(listener.reported(thrown))
                        .describedAs("Saxon throws the exception it reported, so the filter need not log it again")
                        .isTrue());

        final List<StoredError> logged = receiver.getIndicators(ELEMENT).getErrorList();
        assertThat(logged).singleElement().satisfies(error -> {
            assertThat(error.getSeverity()).isEqualTo(Severity.FATAL_ERROR);
            assertThat(error.getMessage()).startsWith("XTDE0540: Ambiguous rule match");
        });
    }

    @Test
    void anotherExceptionIsNotTakenForTheOneReported() throws Exception {
        final ErrorListenerAdaptor listener = new ErrorListenerAdaptor(ELEMENT, new Locations(),
                new LoggingErrorReceiver());
        listener.fatalError(new TransformerException("first"));

        assertThat(listener.reported(new TransformerException("second"))).isFalse();
        assertThat(listener.reported(null)).isFalse();
    }

    @Test
    void theCodeIsAddedOnceAndOnlyWhereThereIsOne() {
        final XPathException coded = new XPathException("Ambiguous rule match", "XTDE0540");

        assertThat(ErrorListenerAdaptor.withCode(coded, "Ambiguous rule match"))
                .isEqualTo("XTDE0540: Ambiguous rule match");
        assertThat(ErrorListenerAdaptor.withCode(coded, "XTDE0540: Ambiguous rule match"))
                .isEqualTo("XTDE0540: Ambiguous rule match");
        assertThat(ErrorListenerAdaptor.withCode(new TransformerException("plain"), "plain"))
                .isEqualTo("plain");
    }


    // --------------------------------------------------------------------------------


    private static final class Locations implements LocationFactory {

        @Override
        public Location create(final int colNo, final int lineNo) {
            return new DefaultLocation(lineNo, colNo);
        }

        @Override
        public Location create() {
            return new DefaultLocation(-1, -1);
        }
    }
}
