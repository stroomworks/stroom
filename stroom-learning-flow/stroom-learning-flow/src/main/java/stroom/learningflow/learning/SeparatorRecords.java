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

import stroom.learningflow.scoring.OutputRecords;
import stroom.util.shared.ElementId;
import stroom.util.shared.Severity;
import stroom.util.shared.StoredError;

import net.sf.saxon.s9api.XdmItem;
import net.sf.saxon.s9api.XdmNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/// Finds a parser's records that are only the line separating one record from the next.
///
/// ausearch writes each event as a block of lines between `----` lines: a command is its SYSCALL, EXECVE,
/// CWD, PATH and PROCTITLE lines together. A parser that splits such a stream on line breaks makes a record of
/// every `----`, and of every line of a block, so the transform can only write a part of the event from each
/// line, or skip it: in LF18H and LF18I one command became five events, each with a part of what happened.
/// The mapping language cannot read a record's neighbours, so only the parser can put the block together.
///
/// A record that holds one value and nothing else, a run of one punctuation character three or more long, is
/// taken for a separator. The split is refused only where the separators look like ausearch's:
///
/// - they recur: at least two of them, making up at least a fifth of the records (27 of LF18I's 76), so that
///   a banner between batches of a long log, or a rule under each of several tables, is left alone;
/// - they separate something: more than one record lies between two of them somewhere, since a separator
///   between single-line records says nothing that the line breaks do not;
/// - what they separate is short: most runs between two of them are a few records, as an event's lines are,
///   not the body of a table.
///
/// A row of a table's rule split into fields (`==== ======`) holds several values, so is not a separator.
public final class SeparatorRecords {

    private static final ElementId RECORDS = new ElementId("Records");
    /// A line that only separates: one punctuation character repeated, e.g. `----` or `====`.
    private static final Pattern SEPARATOR = Pattern.compile("([-=*_#~+.])\\1{2,}");
    /// Every value a record holds, as text: a Data Splitter record's values are attributes.
    private static final String VALUES = "(.//@value, .//text())[normalize-space()] ! normalize-space()";
    /// The least share of the records that are separators.
    static final double LEAST_SHARE = 0.2;
    /// The most records a run between two separators holds to count as short.
    static final int MOST_IN_A_BLOCK = 10;
    /// The least share of the runs between two separators that are short.
    static final double LEAST_SHORT = 0.8;

    private SeparatorRecords() {
    }

    /// Checks a parser's records for separator lines made into records of their own.
    ///
    /// @param output The parser's output, e.g. Data Splitter's `records:2`.
    /// @return Why the split is refused and how to split instead, or empty where it holds no such records or
    ///         the output does not parse.
    public static Optional<StoredError> find(final String output) {
        final Optional<OutputRecords> parsed = OutputRecords.parse(output);
        if (parsed.isEmpty() || parsed.get().records().isEmpty()) {
            return Optional.empty();
        }
        final OutputRecords document = parsed.get();
        final List<XdmNode> records = document.records();
        // Where each separator record is, and what it holds
        final List<Integer> at = new ArrayList<>();
        String separator = null;
        for (int i = 0; i < records.size(); i++) {
            final Optional<String> only = separatorIn(document, records.get(i));
            if (only.isPresent()) {
                at.add(i);
                separator = only.get();
            }
        }
        if (at.size() < 2 || at.size() < LEAST_SHARE * records.size()) {
            return Optional.empty();
        }
        // Each run of records between two separators, by how many records it holds
        int blocks = 0;
        int shortRuns = 0;
        for (int i = 1; i < at.size(); i++) {
            final int between = at.get(i) - at.get(i - 1) - 1;
            if (between > 1) {
                blocks++;
            }
            if (between <= MOST_IN_A_BLOCK) {
                shortRuns++;
            }
        }
        if (blocks == 0 || shortRuns < LEAST_SHORT * (at.size() - 1)) {
            return Optional.empty();
        }
        return Optional.of(new StoredError(Severity.ERROR, null, RECORDS, at.size() + " of the "
                + records.size() + " records hold only \"" + separator + "\", a line that separates records "
                + "rather than being one, and " + blocks + " time(s) more than one record lies between two of "
                + "them: what lies between two separators is one record, of one or more lines. Split on the "
                + "separator so that each record is the lines between two of them, e.g. <split delimiter=\""
                + separator + "\\n\">, and within that split on line breaks, putting each line's fields in a "
                + "<data> named after what the line is, so that two lines' fields of the same name stay apart."));
    }

    // The separator a record holds, where it holds nothing else
    private static Optional<String> separatorIn(final OutputRecords document, final XdmNode record) {
        final List<String> values = new ArrayList<>();
        for (final XdmItem item : document.evaluate(record, VALUES)) {
            values.add(item.getStringValue());
        }
        return values.size() == 1 && SEPARATOR.matcher(values.getFirst()).matches()
                ? Optional.of(values.getFirst())
                : Optional.empty();
    }
}
