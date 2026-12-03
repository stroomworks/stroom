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

import stroom.learningflow.mapping.Mapping.Slot;
import stroom.learningflow.scoring.Leaves;
import stroom.learningflow.scoring.MarkerScorer;

import net.sf.saxon.s9api.XdmNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/// Finds a value that decides on a code without a table, such as
/// `"Outcome/Success": "exists(data[@name='result'][@value='GRANTED'])"`.
///
/// [MappingExpressions] refuses the plain forms of a decision, a comparison with a string or an `if`, but
/// XPath has many more: a predicate on a node's value, `compare()`, a comparison with a value that holds a
/// string, `string-length()`. Each gives a code the sample did not hold the meaning of one it did, which is
/// the fault the language exists to prevent, and none involves a table, so nothing would relearn.
///
/// It is found by experiment, as [UndecidedOutcomes] finds an undecided outcome: each field whose values
/// look like codes is changed to a marker and every slot read again. A slot that reads no table and whose
/// value changes, but not to something holding the marker, decided on the field rather than copying it.
final class HiddenDecisions {

    /// The most records changed, so that the check costs a bounded number of evaluations.
    private static final int MOST_DOCUMENTS = 30;
    /// The most times one field is changed for each value it holds, across the documents and their records.
    private static final int MOST_TRIES = 3;
    private static final Pattern NUMBERED = Pattern.compile("\\[\\d+]");
    /// A code: a word that starts with a letter, and may hold digits, spaces, `_` and `-`.
    private static final Pattern CODE = Pattern.compile("\\p{L}[\\p{L}\\p{N} _-]{0,31}");
    /// The most distinct values a field of codes holds in a sample.
    private static final int MOST_CODES = 12;

    private HiddenDecisions() {
    }

    /// Finds the values that decide on a code without a table.
    ///
    /// @param mapping A mapping that has passed every other check against the sample.
    /// @param profile The target schema's profile, to know which elements hold a yes or no.
    /// @param sample  The sample's documents.
    /// @return One problem per slot found.
    static List<MappingProblem> find(final Mapping mapping, final TargetProfile profile, final List<String> sample) {
        final MappingProbe probe = new MappingProbe(mapping);
        final List<String> documents = sample.subList(0, Math.min(MOST_DOCUMENTS, sample.size()));
        final Map<String, List<String>> values = UndecidedOutcomes.values(documents);
        final Map<String, String> found = new LinkedHashMap<>();
        final Map<String, Integer> tried = new HashMap<>();
        for (final String document : documents) {
            final List<XdmNode> records = probe.records(document);
            final List<MappingProbe.Read> before = records.stream().map(probe::read).toList();
            final Map<String, String> fields = Leaves.fields(document);
            for (final Map.Entry<String, String> leaf : fields.entrySet()) {
                final String path = leaf.getKey();
                final String original = leaf.getValue().strip();
                final String field = NUMBERED.matcher(path).replaceAll("");
                if (!codes(values.getOrDefault(field, List.of()))) {
                    continue;
                }
                // A field's experiment is repeated over a few records for each value it holds, not every
                // record of a document given whole, or the cost would grow with the square of the document's
                // records. Trying each value matters: a decision such as not(…[@value = 'FAILURE']) shows only
                // when the value it tests is the one changed
                final String tryKey = field + "=" + original.toLowerCase(Locale.ROOT);
                if (tried.merge(tryKey, 1, Integer::sum) > MOST_TRIES) {
                    continue;
                }
                final Optional<String> changed = Leaves.withField(document, path, MarkerScorer.MARKER);
                if (changed.isEmpty()) {
                    continue;
                }
                final List<XdmNode> after = probe.records(changed.get());
                if (after.size() != before.size()) {
                    continue;
                }
                for (int i = 0; i < after.size(); i++) {
                    final MappingProbe.Read was = before.get(i);
                    final MappingProbe.Read now = probe.read(after.get(i));
                    if (was.kind() != now.kind()) {
                        // A kind decides on the field, which is what kinds are for
                        continue;
                    }
                    decided(mapping, profile, probe, was, now, original)
                            .forEach(slot -> found.putIfAbsent(slot, UndecidedOutcomes.name(field)));
                }
            }
        }
        final List<MappingProblem> problems = new ArrayList<>();
        found.forEach((slot, field) -> problems.add(new MappingProblem(slot, message(field))));
        return problems;
    }

    private static String message(final String field) {
        return "This value changes when the field " + field + " changes, but not to a copy of it: it decides "
               + "what " + field + " means without a table, so a code the sample did not hold would be given the "
               + "meaning of one it did, and nothing would relearn. Read " + field + " through a table, with a "
               + "row for each value the sample holds, and use the table here.";
    }

    /// The pointers of the slots, reading no table, whose value the change altered but did not copy.
    private static List<String> decided(final Mapping mapping,
                                        final TargetProfile profile,
                                        final MappingProbe probe,
                                        final MappingProbe.Read was,
                                        final MappingProbe.Read now,
                                        final String original) {
        final List<String> decided = new ArrayList<>();
        final Map<String, Slot> event = probe.eventOf(now.kind());
        final int kind = now.kind();
        event.forEach((path, slot) -> {
            if (slot.isRemaining() || !probe.tablesUsedBy(Map.of(path, slot)).isEmpty()) {
                return;
            }
            final String before = probe.evaluate(slot.expression(), was.record(), was.bound())
                    .map(MappingProbe::string)
                    .orElse(null);
            final String after = probe.evaluate(slot.expression(), now.record(), now.bound())
                    .map(MappingProbe::string)
                    .orElse(null);
            final boolean yesOrNo = profile.isBoolean(path.substring(path.lastIndexOf('/') + 1));
            if (before != null && after != null && !before.equals(after)
                && !copied(before, after, original, yesOrNo)) {
                decided.add(pointer(mapping, kind, path));
            }
        });
        return decided;
    }

    /// Whether a field's values look like codes: words that start with a letter and may hold digits and
    /// spaces (`GRANTED`, `E0`, `ACCESS GRANTED`), a few of them, at least one repeated. Numbers are left out:
    /// comparing a number is how a range is written, which the language allows.
    private static boolean codes(final List<String> values) {
        if (values.size() < 2 || !values.stream().allMatch(value -> CODE.matcher(value).matches())) {
            return false;
        }
        final long distinct = values.stream().map(value -> value.toLowerCase(Locale.ROOT)).distinct().count();
        return distinct <= MOST_CODES && distinct < values.size();
    }

    /// Whether a value the marker changed came from the field: it holds the marker, or it is part of the
    /// field's text both before and after (`substring`, `substring-after`, digits taken out), its characters
    /// all in order in the field's value before and in the marker after. What a decision writes, such as
    /// `true`, `false` or a word, is not part of the field's text. An empty result is a copy of nothing only
    /// where the element does not hold a yes or no: an empty yes-or-no is read as yes.
    private static boolean copied(final String before,
                                  final String after,
                                  final String original,
                                  final boolean yesOrNo) {
        if (UndecidedOutcomes.marked(after)) {
            return true;
        }
        final boolean derived = within(after, MarkerScorer.MARKER) && within(before, original);
        return after.isBlank()
                ? derived && !yesOrNo
                : derived;
    }

    /// Whether each character of a value appears, in order, in another, ignoring case.
    private static boolean within(final String value, final String in) {
        final String upper = in.toUpperCase(Locale.ROOT);
        int at = 0;
        for (final char c : value.strip().toUpperCase(Locale.ROOT).toCharArray()) {
            at = upper.indexOf(c, at);
            if (at < 0) {
                return false;
            }
            at++;
        }
        return true;
    }

    /// Where a slot is written: in the shared event, or in a kind's.
    private static String pointer(final Mapping mapping, final int kind, final String path) {
        return mapping.kinds().isEmpty() || !mapping.kinds().get(kind).event().containsKey(path)
                ? MappingProblem.pointer(MappingReader.OUTPUT, path)
                : MappingProblem.pointer("kinds", String.valueOf(kind), MappingReader.OUTPUT, path);
    }
}
