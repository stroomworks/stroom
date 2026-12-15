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

import stroom.learningflow.learning.TargetSchema;
import stroom.learningflow.shared.Check;
import stroom.learningflow.shared.ScorerParameters;
import stroom.learningflow.shared.YieldBasis;
import stroom.learningflow.shared.YieldParameters;
import stroom.learningflow.stage.RecordSkeleton;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import java.util.List;
import java.util.Optional;

/// The yield scorer: output records per unit of input, scored by how close the ratio comes to the
/// expected one, as `min(actual, expected) / max(actual, expected)`, so too many records lose marks just as
/// too few do. A record is a child element of the output's root (or as the record boundary says), which
/// is what a record is in both `records:2` and `event-logging:3` documents. It applies to a step that
/// produced XML; when the basis is input records and the input is not XML, there is nothing to count
/// against, so the scorer does not apply.
public final class YieldScorer implements Scorer {

    private static final ElementId YIELD = new ElementId("Yield");
    /// Declared skips count as records accounted for up to one in this many records, and always one.
    private static final int SKIPS_PER = 10;

    @Override
    public Check type() {
        return Check.YIELD;
    }

    @Override
    public Optional<Score> score(final ScorerParameters parameters,
                                 final Attempted step,
                                 final TargetSchema target) {
        final YieldParameters yield = (YieldParameters) parameters;
        final String output = step.result().output();
        if (output == null || !isXml(output)) {
            return Optional.empty();
        }
        // Count by the record boundary at both ends, otherwise the two disagree: a parser's output of one
        // map holding twelve items is twelve records to the stage, but would be one here.
        final int events = Math.max(0, Records.parsed(output, step.boundary()));
        // The basis describes raw input. A step whose input is already records (a transform after the
        // parser) is judged as one record out per record in, whatever the document's basis; only a basis
        // of records applies the document's expected ratio there (e.g. for a transform that filters out
        // some records).
        final int parsed = isXml(step.input())
                ? Records.parsed(step.input(), step.boundary())
                : -1;
        final boolean recordsIn = parsed >= 0;
        final int skips = Records.skips(output);
        final int counted = recordsIn
                ? accounted(parsed, skips)
                : 0;
        final int records = events + counted;
        final double units = switch (yield.getBasis()) {
            case RECORDS -> recordsIn
                    ? parsed
                    : -1;
            case LINES -> recordsIn
                    ? parsed
                    : step.input().lines().filter(line -> !line.isBlank()).count();
            case BYTES -> recordsIn
                    ? parsed
                    : step.input().length();
        };
        if (units < 0) {
            return Optional.empty();
        }
        final double actual = units == 0
                ? 0.0
                : records / units;
        final double expected = recordsIn && yield.getBasis() != YieldBasis.RECORDS
                ? 1.0
                : yield.getExpectedRatio();
        final double value = actual == expected
                ? 1.0
                : Math.min(actual, expected) / Math.max(actual, expected);
        final List<StoredError> diagnostics = value < 1.0
                ? List.of(new StoredError(Severity.WARNING, null, YIELD,
                records + " record(s) from " + (long) units + " input " + unitName(recordsIn
                        ? YieldBasis.RECORDS
                        : yield.getBasis())
                + " is " + actual + " per unit against an expected " + expected
                + skipped(actual < expected, skips, counted)))
                : List.of();
        return Optional.of(new Score(type(), value, diagnostics));
    }

    /// How many of a translation's declared skips count as records accounted for. A record declared skipped,
    /// such as a header the parser made a record of, was dealt with, not lost: run LF12-11's CSV_MIXED Strict
    /// sessions declared the header skipped to read the whole file, and yield then refused them at 6 of 7. But
    /// were every skip to count, a translation could skip any record it found hard and still pass. A header or
    /// a trailer is a record or so in a stream, not a share of it, so skips count up to one record in ten, and
    /// always one: a stream mostly skipped is for a person to judge, by lowering the feed's expected yield.
    ///
    /// @param recordsIn The records the translation was given.
    /// @param skips     The records it declared skipped.
    /// @return The skips that count.
    static int accounted(final int recordsIn, final int skips) {
        return Math.min(Math.max(skips, 0), Math.max(1, recordsIn / SKIPS_PER));
    }

    /// What the yield message adds where too few records came out and some were declared skipped beyond those
    /// that count. The model is told so, and told not to invent events for records that are not events: the
    /// expected yield is a setting for the feed, and a person who finds that the feed has fewer events can
    /// lower it.
    ///
    /// @param fellShort Whether fewer records came out than expected.
    /// @param skips     The records declared skipped.
    /// @param counted   The skips counted as accounted for.
    /// @return The words to add, or an empty string.
    static String skipped(final boolean fellShort, final int skips, final int counted) {
        if (!fellShort || skips <= counted) {
            return "";
        }
        return ". " + skips + " record(s) were declared skipped, and skips count as accounted for only up to one "
               + "record in ten, here " + counted + ". Translate any skipped record that is an event. Do not make "
               + "up events for records that are not: the expected yield is set for this feed, and a person can "
               + "lower it.";
    }

    /// Whether text looks like XML. A leading `<` is not enough: syslog's priority prefix, e.g. `<38>`,
    /// begins a text line, and reading it as XML would count a syslog stream as having no records. Text
    /// that looks like XML but holds no document (fragments, or a line beginning with a bracketed word)
    /// is treated as text too, which the caller discovers when counting.
    private static boolean isXml(final String text) {
        return text != null && RecordSkeleton.isMarkup(text);
    }

    private static String unitName(final YieldBasis basis) {
        return switch (basis) {
            case RECORDS -> "record(s)";
            case LINES -> "line(s)";
            case BYTES -> "byte(s)";
        };
    }
}
