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

package stroom.learningflow.extraction;

import stroom.util.shared.Location;
import stroom.util.shared.TextRange;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/// How much of an input a Data Splitter configuration consumed: the proportion of characters and of lines
/// that fell inside some record, rather than being skipped, ignored or left unmatched. It backs the input
/// coverage scorer.
///
/// It guards against the most common failure of a model-written splitter: a configuration that produces a
/// believable number of records by quietly discarding everything it could not match. The record count alone
/// cannot show that, but coverage can, and it is cheap to measure because the parser already reports where
/// every record began and ended.
///
/// Line breaks are never counted on either side of the ratio, because the Data Splitter excludes them from
/// record ranges and a line break carries nothing to extract. Blank lines do not count as lines either.
///
/// @param charsCovered   Characters, other than line breaks, inside at least one record range.
/// @param charsTotal     Characters in the input, other than line breaks.
/// @param linesCovered   Non-blank lines with at least one covered character.
/// @param linesTotal     Non-blank lines in the input.
/// @param linesUncovered The one-based numbers of the non-blank lines that no record consumed, in order. They
///                       are shown to the model when coverage falls short.
/// @param merged         The records that took the fields of several lines, each line's again, where each line
///                       was a record of its own. Empty where the records' fields were not given.
public record InputCoverage(int charsCovered,
                            int charsTotal,
                            int linesCovered,
                            int linesTotal,
                            List<Integer> linesUncovered,
                            List<Merged> merged) {

    /// The least share of a line's fields that must appear in the record covering it for the line to count
    /// as consumed. A line whose record wrote none of it, or only a field other lines share (`logon`), was
    /// skipped inside the record's span, not read.
    private static final double WRITTEN = 0.5;
    /// What a line is cut into to compare it with what its record wrote.
    private static final Pattern FIELD_SEPARATORS = Pattern.compile("[,;|\\t ]+");
    // The quotes, brackets and other marks around a field, as in `"GET` or `[21/Sep/2025:23:58:01`
    private static final Pattern ENCLOSING_MARKS = Pattern.compile("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N}]+$");

    public InputCoverage {
        linesUncovered = List.copyOf(linesUncovered);
        merged = List.copyOf(merged);
    }

    public static InputCoverage measure(final String rawInput, final List<TextRange> recordRanges) {
        return measure(rawInput, recordRanges, null);
    }

    /// Measures coverage, counting a line inside a record's span as consumed only where the record wrote
    /// what the line holds, and finding the records that took several lines' fields as one.
    ///
    /// LF18D–F: a learned splitter for a CSV file with a header took the first data line as the header a
    /// second time and matched the rest as one record. Every line lay inside a record's span, so coverage
    /// counted all of it; but nothing was written for the first line, and one record held four lines'
    /// fields, so a translation made one event of four.
    ///
    /// @param rawInput     The input.
    /// @param recordRanges The span of each record, in output order.
    /// @param fields       What each record wrote, in the same order as the spans, or null to count every
    ///                     character inside a span as consumed.
    /// @return The coverage.
    public static InputCoverage measure(final String rawInput,
                                        final List<TextRange> recordRanges,
                                        final List<RecordFields> fields) {
        // Positions are the Data Splitter's, and its reader drops carriage returns and every other
        // control character before it counts a column, so coverage is measured over the same text.
        final String input = asRead(rawInput);
        final int[] lineStarts = lineStarts(input);
        final BitSet covered = new BitSet(input.length());

        final List<Merged> merged = new ArrayList<>();
        for (int index = 0; index < recordRanges.size(); index++) {
            final TextRange range = recordRanges.get(index);
            final int from = offset(input, lineStarts, range.getFrom());
            final int to = offset(input, lineStarts, range.getTo());
            for (int i = from; i <= to && i < input.length(); i++) {
                if (!isLineBreak(input.charAt(i))) {
                    covered.set(i);
                }
            }
            if (fields != null && index < fields.size()) {
                final RecordFields written = fields.get(index);
                final int firstLine = lineOf(lineStarts, from);
                final int lastLine = lineOf(lineStarts, Math.min(to, Math.max(input.length() - 1, 0)));
                int linesInRecord = 0;
                for (int line = firstLine; line <= lastLine; line++) {
                    final String text = lineText(input, lineStarts, line);
                    if (text.isBlank()) {
                        continue;
                    }
                    linesInRecord++;
                    if (!written.wrote(text, WRITTEN)) {
                        // Inside the span but not read: its characters are not consumed
                        covered.clear(Math.max(lineStarts[line], from), Math.min(lineEnd(input, lineStarts, line),
                                to + 1));
                    }
                }
                final List<String> repeated = written.repeatedNames();
                if (linesInRecord > 1 && !repeated.isEmpty()) {
                    merged.add(new Merged(index + 1, firstLine + 1, lastLine + 1, linesInRecord, repeated));
                }
            }
        }

        if (fields != null) {
            namesRead(input, lineStarts, covered, fields);
        }

        int charsTotal = 0;
        int linesTotal = 0;
        int linesCovered = 0;
        final List<Integer> linesUncovered = new ArrayList<>();
        for (int line = 0; line < lineStarts.length; line++) {
            final int start = lineStarts[line];
            final int end = line + 1 < lineStarts.length
                    ? lineStarts[line + 1]
                    : input.length();

            boolean blank = true;
            boolean lineCovered = false;
            for (int i = start; i < end; i++) {
                final char c = input.charAt(i);
                if (isLineBreak(c)) {
                    continue;
                }
                charsTotal++;
                if (!Character.isWhitespace(c)) {
                    blank = false;
                }
                if (covered.get(i)) {
                    lineCovered = true;
                }
            }
            if (!blank) {
                linesTotal++;
                if (lineCovered) {
                    linesCovered++;
                } else {
                    linesUncovered.add(line + 1);
                }
            }
        }

        return new InputCoverage(covered.cardinality(), charsTotal, linesCovered, linesTotal, linesUncovered,
                merged);
    }

    /// Counts as consumed each line that no record took but whose every field is the name of a field the records
    /// wrote: a header read into a variable that names the fields. Run LF12-14-B's CSV_MIXED Strict session wrote
    /// such a splitter three times, which read every line, and it scored 0.92 against 0.95 each time because
    /// the header lay in no record. A header that names only some of the fields is not counted, as its names
    /// were not all read.
    private static void namesRead(final String input,
                                  final int[] lineStarts,
                                  final BitSet covered,
                                  final List<RecordFields> fields) {
        final Set<String> names = new HashSet<>();
        fields.forEach(record -> names.addAll(record.names()));
        if (names.isEmpty()) {
            return;
        }
        for (int line = 0; line < lineStarts.length; line++) {
            final int start = lineStarts[line];
            final int end = lineEnd(input, lineStarts, line);
            if (covered.nextSetBit(start) >= 0 && covered.nextSetBit(start) < end) {
                continue;
            }
            final List<String> parts = parts(lineText(input, lineStarts, line));
            if (parts.size() > 1 && names.containsAll(parts)) {
                for (int i = start; i < end; i++) {
                    if (!isLineBreak(input.charAt(i))) {
                        covered.set(i);
                    }
                }
            }
        }
    }

    // A line's fields, without the quotes and brackets around them
    private static List<String> parts(final String line) {
        return FIELD_SEPARATORS.splitAsStream(line.strip())
                .map(part -> ENCLOSING_MARKS.matcher(part).replaceAll(""))
                .filter(part -> !part.isEmpty())
                .toList();
    }

    /// The share of the input's non-blank lines that a merged record took after its first: lines that should
    /// each have been a record, and are not.
    ///
    /// @return The share, from 0 (no record merged lines) to just under 1.
    public double mergedRatio() {
        final int extra = merged.stream().mapToInt(record -> record.lines() - 1).sum();
        return linesTotal == 0
                ? 0.0
                : (double) extra / linesTotal;
    }

    private static int lineOf(final int[] lineStarts, final int offset) {
        int line = 0;
        while (line + 1 < lineStarts.length && lineStarts[line + 1] <= offset) {
            line++;
        }
        return line;
    }

    private static int lineEnd(final String input, final int[] lineStarts, final int line) {
        return line + 1 < lineStarts.length
                ? lineStarts[line + 1]
                : input.length();
    }

    private static String lineText(final String input, final int[] lineStarts, final int line) {
        return input.substring(lineStarts[line], lineEnd(input, lineStarts, line)).replace("\n", "");
    }

    public double charRatio() {
        return ratio(charsCovered, charsTotal);
    }

    public double lineRatio() {
        return ratio(linesCovered, linesTotal);
    }

    private static double ratio(final int covered, final int total) {
        return total == 0
                ? 1.0
                : (double) covered / total;
    }

    // Returns the offset at which each line begins, so that a one-based line and column pair can be turned
    // into an index into the input. A trailing line break starts a final, empty line, which is harmless.
    private static int[] lineStarts(final String input) {
        int lines = 1;
        for (int i = 0; i < input.length(); i++) {
            if (input.charAt(i) == '\n') {
                lines++;
            }
        }
        final int[] starts = new int[lines];
        int line = 1;
        for (int i = 0; i < input.length(); i++) {
            if (input.charAt(i) == '\n') {
                starts[line++] = i + 1;
            }
        }
        return starts;
    }

    private static int offset(final String input, final int[] lineStarts, final Location location) {
        final int line = Math.min(Math.max(location.getLineNo(), 1), lineStarts.length) - 1;
        final int offset = lineStarts[line] + Math.max(location.getColNo(), 1) - 1;
        return Math.min(offset, input.length());
    }

    private static boolean isLineBreak(final char c) {
        return c == '\n' || c == '\r';
    }

    static String asRead(final String input) {
        final StringBuilder read = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            final char c = input.charAt(i);
            if (c >= ' ' || c == '\n' || c == '\t') {
                read.append(c);
            }
        }
        return read.toString();
    }


    // --------------------------------------------------------------------------------


    /// What one record wrote: the values and names of its fields, and its fields' names in order.
    ///
    /// @param values Every value and name the record wrote, and the text of its elements.
    /// @param names  The names of its fields, in order, each as often as it was written.
    public record RecordFields(Set<String> values, List<String> names) {

        public RecordFields {
            values = Set.copyOf(values);
            names = List.copyOf(names);
        }

        /// Whether the record wrote at least a share of a line's fields. A field counts where a value holds
        /// it or it holds a value, so that a fixed-width line's `20260921091500ALICE` counts for `ALICE`, and
        /// is matched without the quotes and brackets around it, which a parser does not write.
        boolean wrote(final String line, final double share) {
            final List<String> parts = FIELD_SEPARATORS.splitAsStream(line.strip())
                    .map(part -> ENCLOSING_MARKS.matcher(part).replaceAll(""))
                    .filter(part -> part.length() > 1)
                    .toList();
            if (parts.isEmpty()) {
                return true;
            }
            final long found = parts.stream()
                    .filter(part -> values.stream().anyMatch(value -> value.length() > 1
                                                                      && (value.contains(part)
                                                                          || part.contains(value))))
                    .count();
            return found >= share * parts.size();
        }

        /// The field names of one line, where the record's names are that one sequence written again and
        /// again, as a record that took several lines of one form writes them. A record of several lines of
        /// different forms (an auditd event: SYSCALL, EXECVE, CWD) repeats only the names the forms share,
        /// and is one record by design.
        ///
        /// @return The sequence's names, or none where the names are not one sequence repeated.
        List<String> repeatedNames() {
            final int count = names.size();
            for (int period = 1; period <= count / 2; period++) {
                if (count % period == 0 && repeats(period)) {
                    return List.copyOf(new LinkedHashSet<>(names.subList(0, period)));
                }
            }
            return List.of();
        }

        private boolean repeats(final int period) {
            for (int i = period; i < names.size(); i++) {
                if (!names.get(i).equals(names.get(i % period))) {
                    return false;
                }
            }
            return true;
        }
    }


    // --------------------------------------------------------------------------------


    /// A record that took several lines' fields, each line's again.
    ///
    /// @param record    The record's one-based number.
    /// @param firstLine The first line it took.
    /// @param lastLine  The last line it took.
    /// @param lines     How many non-blank lines it took.
    /// @param repeated  The field names it wrote more than once.
    public record Merged(int record, int firstLine, int lastLine, int lines, List<String> repeated) {

        public Merged {
            repeated = List.copyOf(repeated);
        }
    }
}
