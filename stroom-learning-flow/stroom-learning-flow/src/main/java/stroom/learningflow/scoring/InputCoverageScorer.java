/*
 * Copyright 2016-2026 Crown Copyright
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

package stroom.learningflow.scoring;

import stroom.learningflow.extraction.InputCoverage;
import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.ScorerParameters;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.w3c.dom.Text;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.xml.parsers.ParserConfigurationException;

/// The input coverage scorer: the share of the input's characters that the parser consumed. Lines are
/// counted and named in the diagnostic, so the model is told which lines it missed, but they do not set
/// the score. On a sample of seven lines, a header line is a seventh of the input by lines but a
/// sixteenth by characters, and in practice that difference decided promotions. Scoring by characters
/// means a dropped header costs only its size, as does a dropped record. It applies only to a step that
/// reports record ranges (an extraction step), and only when the step produced output; a step that did
/// not run has nothing to cover and is failed by the compile check.
public final class InputCoverageScorer implements Scorer {

    private static final ElementId COVERAGE = new ElementId("InputCoverage");
    private static final int UNCOVERED_LINES_SHOWN = 5;

    @Override
    public Check type() {
        return Check.COVERAGE;
    }

    @Override
    public Optional<Score> score(final ScorerParameters parameters,
                                 final Attempted step,
                                 final TargetSchema target) {
        if (step.result().output() == null || step.result().recordRanges().isEmpty()) {
            return Optional.empty();
        }
        final InputCoverage coverage = InputCoverage.measure(step.input(), step.result().recordRanges(),
                fieldsOf(step.result().output()));
        // Lines a record took after its first, each of which should have been a record, count against the
        // split as lines it did not consume do
        final double value = coverage.charRatio() * (1.0 - coverage.mergedRatio());
        final List<StoredError> diagnostics = new ArrayList<>();
        if (coverage.charRatio() < 1.0 || coverage.lineRatio() < 1.0) {
            diagnostics.add(new StoredError(Severity.WARNING, null, COVERAGE,
                    "The split consumed " + coverage.linesCovered() + " of " + coverage.linesTotal()
                    + " lines and " + coverage.charsCovered() + " of " + coverage.charsTotal()
                    + " characters; the rest of the input was discarded, or lay inside a record that wrote "
                    + "nothing of it" + uncovered(coverage)));
        }
        coverage.merged().stream().limit(UNCOVERED_LINES_SHOWN).forEach(merged ->
                diagnostics.add(new StoredError(Severity.WARNING, null, COVERAGE,
                        "Record " + merged.record() + " took lines " + merged.firstLine() + " to "
                        + merged.lastLine() + " as one, writing " + String.join(", ", merged.repeated())
                        + " once for each line: each of those lines is a record of its own. Cut one record "
                        + "per line.")));
        return Optional.of(new Score(type(), value, diagnostics));
    }

    /// Reads what each record of a Data Splitter's output wrote, in order: every name and value, and the
    /// text of its elements, and the names of its `data` fields.
    ///
    /// @param output The `records:2` output.
    /// @return What each record wrote, or null where the output cannot be read, so that coverage is
    ///         measured by the records' spans alone.
    static List<InputCoverage.RecordFields> fieldsOf(final String output) {
        final Document document;
        try {
            document = ConfinedXml.document(output);
        } catch (final ParserConfigurationException | SAXException | IOException e) {
            return null;
        }
        final List<InputCoverage.RecordFields> fields = new ArrayList<>();
        for (Node child = document.getDocumentElement().getFirstChild(); child != null;
             child = child.getNextSibling()) {
            if (child instanceof final Element record) {
                final Set<String> values = new HashSet<>();
                final List<String> names = new ArrayList<>();
                final NodeList elements = record.getElementsByTagNameNS("*", "*");
                for (int i = 0; i < elements.getLength(); i++) {
                    final Element element = (Element) elements.item(i);
                    final String name = element.getAttribute("name");
                    final String value = element.getAttribute("value");
                    if (!name.isEmpty()) {
                        values.add(name);
                        if ("data".equals(element.getLocalName())) {
                            names.add(name);
                        }
                    }
                    if (!value.isEmpty()) {
                        values.add(value);
                    }
                    if (element.getFirstChild() instanceof final Text text && !text.getData().isBlank()) {
                        values.add(text.getData().strip());
                    }
                }
                fields.add(new InputCoverage.RecordFields(values, names));
            }
        }
        return fields;
    }

    /// Lists the first few lines that nothing consumed, so the model can see what it missed rather than
    /// only how much.
    private static String uncovered(final InputCoverage coverage) {
        final List<Integer> lines = coverage.linesUncovered();
        if (lines.isEmpty()) {
            return "";
        }
        final List<Integer> shown = lines.subList(0, Math.min(lines.size(), UNCOVERED_LINES_SHOWN));
        return ". Lines not consumed: " + shown.stream().map(String::valueOf).collect(Collectors.joining(", "))
               + (lines.size() > shown.size()
                ? " and " + (lines.size() - shown.size()) + " more"
                : "");
    }
}
