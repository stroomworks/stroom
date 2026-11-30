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

package stroom.learningflow.transformation;

import net.sf.saxon.TransformerFactoryImpl;
import net.sf.saxon.trans.XPathException;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.xml.transform.ErrorListener;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.stream.StreamResult;
import javax.xml.transform.stream.StreamSource;

import static org.assertj.core.api.Assertions.assertThat;

/// Tests that a learned stylesheet cannot give a record to the wrong template rule without saying so: the
/// static scan for ties ([TemplateTies#ambiguities]) and the setting that makes Saxon stop on one
/// ([TemplateTies#strict]). The records-jsonl translation reviewed in
/// `docs/learning-flow-translation-review.md` (proposal A2) is the motivating case: its catch-all tied with
/// its login and logout templates, and Saxon gave every record to the catch-all.
class TestTemplateTies {

    private static final String XSL = "http://www.w3.org/1999/XSL/Transform";

    /// records-jsonl's three templates, as learned.
    private static final String RECORDS_JSONL = """
            <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                xpath-default-namespace="http://www.w3.org/2005/xpath-functions">
              <xsl:template match="/"><out><xsl:apply-templates select="/map/map"/></out></xsl:template>
              <xsl:template match="/map/map[string[@key='kind'] = 'login']"><Login/></xsl:template>
              <xsl:template match="/map/map[string[@key='kind'] = 'logout']"><Logout/></xsl:template>
              <xsl:template match="/map/map"><Skipped/></xsl:template>
            </xsl:stylesheet>""";

    /// The same, fixed.
    private static final String RECORDS_JSONL_FIXED = RECORDS_JSONL.replace(
            "<xsl:template match=\"/map/map\">", "<xsl:template match=\"/map/map\" priority=\"-1\">");

    /// One login record and one of another kind, as the JSON parser writes them.
    private static final String SAMPLE = """
            <map xmlns="http://www.w3.org/2005/xpath-functions">
              <map><string key="kind">login</string></map>
              <map><string key="kind">other</string></map>
            </map>""";

    @Nested
    class Ambiguities {

        @Test
        void theRecordsJsonlCatchAllIsReported() {
            assertThat(TemplateTies.ambiguities(RECORDS_JSONL))
                    .singleElement()
                    .asString()
                    .contains("'/map/map'")
                    .contains("'/map/map[string[@key='kind'] = 'login']'")
                    .contains("'/map/map[string[@key='kind'] = 'logout']'")
                    .contains("priority=\"-1\"")
                    .contains(TemplateTies.ERROR_CODE);
        }

        @Test
        void theFixIsNotReported() {
            assertThat(TemplateTies.ambiguities(RECORDS_JSONL_FIXED)).isEmpty();
        }

        @Test
        void aSingleStepCatchAllIsNotReported() {
            // `Event` has the default priority 0, so `Event[...]` (0.5) already wins
            assertThat(TemplateTies.ambiguities(stylesheet("""
                    <xsl:template match="Event[EventID = 4624]"><Logon/></xsl:template>
                    <xsl:template match="Event"><Skipped/></xsl:template>"""))).isEmpty();
        }

        @Test
        void theSameTieWrittenWithOtherSpacingIsReported() {
            assertThat(TemplateTies.ambiguities(stylesheet("""
                    <xsl:template match="/map / map [ string[@key='kind'] = 'login' ]"><Login/></xsl:template>
                    <xsl:template match=" /map/map "><Skipped/></xsl:template>"""))).hasSize(1);
        }

        @Test
        void templatesInDifferentModesDoNotTie() {
            assertThat(TemplateTies.ambiguities(stylesheet("""
                    <xsl:template match="/map/map[string]" mode="a"><A/></xsl:template>
                    <xsl:template match="/map/map" mode="b"><B/></xsl:template>"""))).isEmpty();
        }

        @Test
        void aTieInANamedModeSaysWhichMode() {
            assertThat(TemplateTies.ambiguities(stylesheet("""
                    <xsl:template match="/map/map[string]" mode="ev"><A/></xsl:template>
                    <xsl:template match="/map/map" mode="ev"><B/></xsl:template>""")))
                    .singleElement()
                    .asString()
                    .contains("in mode 'ev'");
        }

        @Test
        void aTieInTheDefaultModeAStylesheetSetsIsReported() {
            assertThat(TemplateTies.ambiguities("""
                    <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                        default-mode="ev">
                      <xsl:template match="/map/map[string]"><A/></xsl:template>
                      <xsl:template match="/map/map"><B/></xsl:template>
                    </xsl:stylesheet>""")).hasSize(1);
        }

        @Test
        void aModeSettingThatAllowsTiesIsReported() {
            assertThat(TemplateTies.ambiguities(stylesheet("""
                    <xsl:mode on-multiple-match="use-last"/>
                    <xsl:mode name="ev" warning-on-multiple-match="no"/>""")))
                    .satisfiesExactly(
                            fault -> assertThat(fault).contains("unnamed mode").contains("use-last"),
                            fault -> assertThat(fault).contains("'ev'").contains("warning-on-multiple-match"));
        }

        @Test
        void aModeSetToFailIsNotReported() {
            // What strict adds must not be refused when the model's stylesheet already says it, e.g. one read
            // back from a stored translation
            assertThat(TemplateTies.ambiguities(TemplateTies.strict(RECORDS_JSONL_FIXED))).isEmpty();
            assertThat(TemplateTies.ambiguities(stylesheet("<xsl:mode on-multiple-match=\"fail\"/>"))).isEmpty();
        }

        @Test
        void aCatchAllAroundApplyTemplatesIsReported() {
            assertThat(TemplateTies.ambiguities(stylesheet("""
                    <xsl:template match="/">
                      <xsl:try><xsl:apply-templates/><xsl:catch><Caught/></xsl:catch></xsl:try>
                    </xsl:template>""")))
                    .singleElement()
                    .asString()
                    .contains("every error");
        }

        @Test
        void aCatchOfTheTieCodeIsReported() {
            assertThat(TemplateTies.ambiguities(stylesheet("""
                    <xsl:template match="/" xmlns:err="http://www.w3.org/2005/xqt-errors">
                      <xsl:try><xsl:apply-templates/>
                        <xsl:catch errors="err:XTDE0540"><Caught/></xsl:catch></xsl:try>
                    </xsl:template>"""))).hasSize(1);
        }

        @Test
        void aCatchOfOtherErrorsIsNotReported() {
            assertThat(TemplateTies.ambiguities(stylesheet("""
                    <xsl:template match="/" xmlns:err="http://www.w3.org/2005/xqt-errors">
                      <xsl:try><xsl:apply-templates/>
                        <xsl:catch errors="err:FORG0001 err:FOCA0002"><Caught/></xsl:catch></xsl:try>
                    </xsl:template>"""))).isEmpty();
        }

        @Test
        void aCatchAllWithNoTemplateRuleInsideIsNotReported() {
            assertThat(TemplateTies.ambiguities(stylesheet("""
                    <xsl:template match="/">
                      <xsl:try select="xs:integer('x')" xmlns:xs="http://www.w3.org/2001/XMLSchema">
                        <xsl:catch><Caught/></xsl:catch></xsl:try>
                    </xsl:template>"""))).isEmpty();
        }

        @Test
        void aStylesheetThatCannotBeReadIsLeftToTheCompileCheck() {
            assertThat(TemplateTies.ambiguities("<xsl:stylesheet")).isEmpty();
            assertThat(TemplateTies.ambiguities(null)).isEmpty();
        }

        @Test
        void noScenarioStylesheetIsReported() throws IOException {
            // The check is no use if it refuses the translations Learning Flow already learns
            for (final Path stylesheet : scenarioStylesheets()) {
                assertThat(TemplateTies.ambiguities(Files.readString(stylesheet)))
                        .describedAs(stylesheet.getFileName().toString())
                        .isEmpty();
            }
        }
    }

    @Nested
    class Strict {

        @Test
        void theUnnamedModeIsDeclaredOnTheRootsLine() {
            final String strict = TemplateTies.strict(RECORDS_JSONL);

            assertThat(strict).contains("on-multiple-match=\"fail\"");
            assertThat(strict.lines().count())
                    .describedAs("every line keeps its number")
                    .isEqualTo(RECORDS_JSONL.lines().count());
            assertThat(strict.lines().toList().subList(2, (int) strict.lines().count()))
                    .describedAs("only the root's start tag changes")
                    .isEqualTo(RECORDS_JSONL.lines().toList().subList(2, (int) RECORDS_JSONL.lines().count()));
        }

        @Test
        void eachNamedModeIsDeclaredButNotTheSpecialValues() {
            final String strict = TemplateTies.strict(stylesheet("""
                    <xsl:template match="/"><xsl:apply-templates mode="a #current"/></xsl:template>
                    <xsl:template match="x" mode="b #default"/>
                    <xsl:template match="y" mode="#all"/>"""));

            assertThat(strict).contains("name=\"a\"").contains("name=\"b\"");
            assertThat(strict).doesNotContain("name=\"#");
            assertThat(countOf(strict, "on-multiple-match=\"fail\"")).isEqualTo(3);
        }

        @Test
        void aDefaultModeIsDeclared() {
            final String strict = TemplateTies.strict("""
                    <xsl:stylesheet version="3.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                        default-mode="ev"><xsl:template match="x"/></xsl:stylesheet>""");

            assertThat(strict).contains("name=\"ev\" on-multiple-match=\"fail\"");
        }

        @Test
        void aModeInANamespaceIsDeclaredByItsExpandedName() {
            final String strict = TemplateTies.strict(stylesheet("""
                    <xsl:template match="x" mode="m:ev" xmlns:m="urn:modes"/>"""));

            assertThat(strict).contains("name=\"Q{urn:modes}ev\"");
        }

        @Test
        void theModelsOwnDeclarationIsGivenTheSettingRatherThanASecondOne() {
            final String strict = TemplateTies.strict(stylesheet("""
                    <xsl:mode on-no-match="shallow-skip"
                        warning-on-multiple-match="no"/>"""));

            assertThat(countOf(strict, "<xsl:mode")).isEqualTo(1);
            assertThat(strict).contains("<xsl:mode on-multiple-match=\"fail\" on-no-match=\"shallow-skip\"");
            assertThat(strict).doesNotContain("warning-on-multiple-match");
            assertThat(strict.lines().count())
                    .describedAs("the removed attribute leaves its line break behind")
                    .isEqualTo(stylesheet("""
                            <xsl:mode on-no-match="shallow-skip"
                                warning-on-multiple-match="no"/>""").lines().count());
        }

        @Test
        void aModelsUseLastIsReplaced() {
            final String strict = TemplateTies.strict(stylesheet("<xsl:mode on-multiple-match=\"use-last\"/>"));

            assertThat(strict).contains("on-multiple-match=\"fail\"").doesNotContain("use-last");
        }

        @Test
        void anotherPrefixForTheXsltNamespaceWorks() {
            final String strict = TemplateTies.strict("""
                    <x:transform version="2.0" xmlns:x="http://www.w3.org/1999/XSL/Transform">
                      <x:mode on-no-match="shallow-skip"/><x:template match="a"/></x:transform>""");

            assertThat(strict).contains("<x:mode on-multiple-match=\"fail\" on-no-match=\"shallow-skip\"/>");
            assertThat(countOf(strict, "mode ")).isEqualTo(1);
        }

        @Test
        void awkwardTextBeforeAndInTheRootDoesNotMoveTheInsertionPoint() {
            final String stylesheet = """
                    <?xml version="1.0"?>
                    <!-- a <comment> with > in it -->
                    <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                        exclude-result-prefixes="a>b"><xsl:template match="a"/></xsl:stylesheet>""";

            final String strict = TemplateTies.strict(stylesheet);

            assertThat(strict).contains("exclude-result-prefixes=\"a>b\"><xsl:mode xmlns:xsl=\"" + XSL
                                        + "\" on-multiple-match=\"fail\"/><xsl:template");
        }

        @Test
        void aSimplifiedStylesheetIsUnchanged() {
            final String simplified = """
                    <Events xsl:version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
                      <xsl:value-of select="."/></Events>""";

            assertThat(TemplateTies.strict(simplified)).isEqualTo(simplified);
        }

        @Test
        void applyingItTwiceIsTheSameAsOnce() {
            for (final String stylesheet : List.of(RECORDS_JSONL,
                    stylesheet("<xsl:mode on-no-match=\"shallow-skip\" warning-on-multiple-match=\"no\"/>"),
                    stylesheet("<xsl:template match=\"x\" mode=\"a\"/>"))) {
                final String once = TemplateTies.strict(stylesheet);
                assertThat(TemplateTies.strict(once)).isEqualTo(once);
            }
        }

        @Test
        void whatCannotBeReadIsUnchanged() {
            assertThat(TemplateTies.strict("<xsl:stylesheet")).isEqualTo("<xsl:stylesheet");
            assertThat(TemplateTies.strict(null)).isNull();
        }

        @Test
        void everyScenarioStylesheetStillRunsTheSame() throws Exception {
            // Strict changes nothing for a stylesheet with no ties, so the translations already learned must
            // write exactly what they wrote before. Only the stylesheets whose input is XML of the same name
            // (gateway-audit, nested-entries) can be run without their parser.
            int ran = 0;
            for (final Path path : scenarioStylesheets()) {
                final String stylesheet = Files.readString(path);
                final Path input = Path.of(path.toString().replaceAll("\\.xsl$", ".xml"));
                if (!Files.exists(input)) {
                    continue;
                }
                final String sample = Files.readString(input);
                assertThat(run(TemplateTies.strict(stylesheet), sample).output())
                        .describedAs(path.getFileName().toString())
                        .isEqualTo(run(stylesheet, sample).output());
                ran++;
            }
            assertThat(ran).isGreaterThanOrEqualTo(2);
        }
    }

    /// The behaviour of Saxon itself that [TemplateTies#strict] relies on, checked with the Saxon that
    /// Stroom uses, so that an upgrade that changes it fails here.
    @Nested
    class WithSaxon {

        @Test
        void aTieIsOnlyAWarningUntilTheStylesheetIsStrict() throws Exception {
            final Ran asLearned = run(RECORDS_JSONL, SAMPLE);
            assertThat(asLearned.code()).isNull();
            assertThat(asLearned.output()).contains("<Skipped/><Skipped/>");

            assertThat(run(TemplateTies.strict(RECORDS_JSONL), SAMPLE).code())
                    .isEqualTo(TemplateTies.ERROR_CODE);
        }

        @Test
        void theFixRunsCleanWhenStrict() throws Exception {
            final Ran fixed = run(TemplateTies.strict(RECORDS_JSONL_FIXED), SAMPLE);
            assertThat(fixed.code()).isNull();
            assertThat(fixed.output()).contains("<Login/><Skipped/>");
        }

        @Test
        void aTieTheScanCannotSeeStillStops() throws Exception {
            final String twoPredicates = stylesheetForSample("""
                    <xsl:template match="/map/map[string[@key='kind']]"><A/></xsl:template>
                    <xsl:template match="/map/map[string[@key='kind'] = 'login']"><B/></xsl:template>""");

            assertThat(TemplateTies.ambiguities(twoPredicates)).isEmpty();
            assertThat(run(TemplateTies.strict(twoPredicates), SAMPLE).code()).isEqualTo(TemplateTies.ERROR_CODE);
        }

        @Test
        void theModelsOwnModeDeclarationAfterTheRootCannotUndoIt() throws Exception {
            // Saxon lets a later declaration of a mode undo an earlier one even when it does not mention the
            // setting, which is why strict sets it on the model's declaration rather than adding its own
            final String withModelsMode = RECORDS_JSONL.replace("<xsl:template match=\"/\">",
                    "<xsl:mode on-no-match=\"shallow-skip\"/><xsl:template match=\"/\">");

            assertThat(run(TemplateTies.strict(withModelsMode), SAMPLE).code()).isEqualTo(TemplateTies.ERROR_CODE);
        }

        @Test
        void aTieInTheStylesheetsDefaultModeStops() throws Exception {
            final String inDefaultMode = RECORDS_JSONL.replace("version=\"2.0\"",
                    "version=\"3.0\" default-mode=\"ev\"");

            assertThat(run(inDefaultMode, SAMPLE).code()).isNull();
            assertThat(run(TemplateTies.strict(inDefaultMode), SAMPLE).code()).isEqualTo(TemplateTies.ERROR_CODE);
        }

        @Test
        void aModeInANamespaceIsMatchedByItsExpandedName() throws Exception {
            final String namespaced = stylesheetForSample("""
                    <xsl:template match="/" priority="1"><out><xsl:apply-templates select="/map/map"
                        mode="m:ev" xmlns:m="urn:modes"/></out></xsl:template>
                    <xsl:template match="/map/map[string[@key='kind'] = 'login']" mode="m:ev"
                        xmlns:m="urn:modes"><Login/></xsl:template>
                    <xsl:template match="/map/map" mode="m:ev" xmlns:m="urn:modes"><Skipped/></xsl:template>""");

            assertThat(run(TemplateTies.strict(namespaced), SAMPLE).code()).isEqualTo(TemplateTies.ERROR_CODE);
        }

        @Test
        void aSampleWithoutTheTiedRecordDoesNotStop() throws Exception {
            final String noLogin = SAMPLE.replace("login", "other");

            assertThat(run(TemplateTies.strict(RECORDS_JSONL), noLogin).code()).isNull();
        }
    }

    private static String stylesheet(final String body) {
        return "<xsl:stylesheet version=\"3.0\" xmlns:xsl=\"" + XSL + "\">\n" + body + "\n</xsl:stylesheet>";
    }

    private static String stylesheetForSample(final String body) {
        return "<xsl:stylesheet version=\"2.0\" xmlns:xsl=\"" + XSL + "\"\n"
               + "    xpath-default-namespace=\"http://www.w3.org/2005/xpath-functions\">\n"
               + "<xsl:template match=\"/\"><out><xsl:apply-templates select=\"/map/map\"/></out></xsl:template>\n"
               + body + "\n</xsl:stylesheet>";
    }

    private static int countOf(final String text, final String part) {
        int count = 0;
        int at = text.indexOf(part);
        while (at >= 0) {
            count++;
            at = text.indexOf(part, at + part.length());
        }
        return count;
    }

    private static List<Path> scenarioStylesheets() throws IOException {
        final Path fixtures = Path.of("src/testFixtures/resources/stroom/learningflow/scenario");
        try (Stream<Path> files = Files.list(fixtures)) {
            return files.filter(p -> p.getFileName().toString().endsWith(".xsl")).sorted().toList();
        }
    }

    // Runs a stylesheet with plain Saxon, as the XSLT filter does: warnings are reported and recovered from,
    // and a fatal error stops the transform
    private static Ran run(final String stylesheet, final String input) throws TransformerException {
        final TransformerFactoryImpl factory = new TransformerFactoryImpl();
        final List<String> warnings = new ArrayList<>();
        final Transformer transformer = factory.newTemplates(new StreamSource(new StringReader(stylesheet)))
                .newTransformer();
        transformer.setErrorListener(new ErrorListener() {
            @Override
            public void warning(final TransformerException exception) {
                warnings.add(exception.getMessage());
            }

            @Override
            public void error(final TransformerException exception) {
                warnings.add(exception.getMessage());
            }

            @Override
            public void fatalError(final TransformerException exception) {
                // Thrown by Saxon after this
            }
        });
        final StringWriter output = new StringWriter();
        try {
            transformer.transform(new StreamSource(new StringReader(input)), new StreamResult(output));
        } catch (final XPathException e) {
            return new Ran(null, e.getErrorCodeLocalPart());
        }
        return new Ran(output.toString(), null);
    }


    // --------------------------------------------------------------------------------


    // What a run wrote, or the code of the error it stopped on
    private record Ran(String output, String code) {

    }
}
