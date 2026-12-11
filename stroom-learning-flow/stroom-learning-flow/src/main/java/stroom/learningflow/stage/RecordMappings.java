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

package stroom.learningflow.stage;

import stroom.learningflow.scoring.OutputRecords;
import stroom.learningflow.shared.RecordOutcome;
import stroom.learningflow.shared.ReviewedMapping;
import stroom.learningflow.shared.ReviewedRecord;

import net.sf.saxon.s9api.XdmNode;
import net.sf.saxon.s9api.XdmNodeKind;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/// Groups a stream's reviewed records by what the translation turned each into, so that a person reviewing it
/// reads each thing it learned once rather than once per record ([ReviewedMapping]).
///
/// An event is read as event-logging writes one: its `EventDetail` holds a `TypeId`, then (after an optional
/// `Description`, `Classification` and `Purpose`) one branch saying what happened, such as `Authenticate`,
/// whose `Action` (or `Type`, where the branch has no action) says how, and whose `Outcome/Success` says
/// whether it worked. An event with no `EventDetail` (another target schema) is known only by its element's
/// name.
public final class RecordMappings {

    /// Joins the parts of a record that became several events, in order.
    static final String EVENT_SEPARATOR = "; ";
    /// The words for an event whose outcome says it failed.
    static final String FAILURE = "Failure";
    /// The words for an event whose outcome says it succeeded, or says nothing, as the schema means.
    static final String SUCCESS = "Success";

    /// The elements of an `EventDetail` that come before its branch and aren't one.
    private static final Set<String> NOT_BRANCHES = Set.of("TypeId", "Description", "Classification", "Purpose");
    /// Separates the parts of a mapping's key. A unit separator can't appear in XML text.
    private static final String KEY_SEPARATOR = "\u001f";

    private RecordMappings() {
        // Static utility
    }

    /// Groups records by what the translation turned each into.
    ///
    /// @param records The records, in stream order.
    /// @return The mappings, in the order each first appears in the stream, and the key of each record's.
    public static Mapped group(final List<ReviewedRecord> records) {
        final Map<String, Builder> byKey = new LinkedHashMap<>();
        final Map<Integer, String> keyByRecord = new LinkedHashMap<>();
        for (final ReviewedRecord record : records) {
            final Shape shape = shapeOf(record);
            keyByRecord.put(record.getNumber(), shape.key());
            byKey.computeIfAbsent(shape.key(), key -> new Builder(shape)).add(record);
        }
        return new Mapped(byKey.values().stream()
                .map(Builder::build)
                .toList(), keyByRecord);
    }

    /// Reads what one record became: the key it is grouped by, and the values that name its mapping.
    ///
    /// @param record The record.
    /// @return Its shape.
    static Shape shapeOf(final ReviewedRecord record) {
        final RecordOutcome outcome = record.getOutcome() == null
                ? RecordOutcome.NOTHING
                : record.getOutcome();
        return switch (outcome) {
            case SKIPPED -> new Shape(outcome, null, null, null, record.getSkipReason());
            // A problem names the record it was met on, so records that became nothing are one mapping, and the
            // first problem met stands for them
            case NOTHING -> new Shape(outcome, null, null, null, record.getProblem());
            case UNKNOWN -> {
                final List<Event> events = eventsOf(record.getOutput());
                yield new Shape(outcome, joined(events.stream().map(Event::typeId)), null, null, null);
            }
            case EVENT, EVENTS -> {
                final List<Event> events = eventsOf(record.getOutput());
                yield new Shape(outcome,
                        joined(events.stream().map(Event::typeId)),
                        joined(events.stream().map(Event::action)),
                        joined(events.stream().map(Event::outcome)),
                        null);
            }
        };
    }

    // Reads each event of a record's output
    private static List<Event> eventsOf(final String output) {
        final Optional<OutputRecords> parsed = OutputRecords.parse(output);
        return parsed.map(records -> records.records().stream()
                        .map(RecordMappings::eventOf)
                        .toList())
                .orElse(List.of());
    }

    // Reads one event: its TypeId, schema action and outcome; or, without an EventDetail, its element's name
    private static Event eventOf(final XdmNode event) {
        final XdmNode detail = child(event, "EventDetail");
        if (detail == null) {
            return new Event(null, event.getNodeName().getLocalName(), null);
        }
        final XdmNode typeId = child(detail, "TypeId");
        final XdmNode branch = elements(detail)
                .filter(child -> !NOT_BRANCHES.contains(child.getNodeName().getLocalName()))
                .findFirst()
                .orElse(null);
        if (branch == null) {
            return new Event(text(typeId), null, null);
        }
        final XdmNode how = Optional.ofNullable(child(branch, "Action"))
                .orElseGet(() -> child(branch, "Type"));
        final String branchName = branch.getNodeName().getLocalName();
        final String action = text(how) == null
                ? branchName
                : branchName + " / " + text(how);
        final XdmNode success = Optional.ofNullable(child(branch, "Outcome"))
                .map(outcome -> child(outcome, "Success"))
                .orElse(null);
        final String outcome = "false".equalsIgnoreCase(text(success))
                ? FAILURE
                : SUCCESS;
        return new Event(text(typeId), action, outcome);
    }

    private static Stream<XdmNode> elements(final XdmNode parent) {
        final List<XdmNode> elements = new ArrayList<>();
        for (final XdmNode child : parent.children()) {
            if (child.getNodeKind() == XdmNodeKind.ELEMENT) {
                elements.add(child);
            }
        }
        return elements.stream();
    }

    private static XdmNode child(final XdmNode parent, final String localName) {
        return elements(parent)
                .filter(child -> localName.equals(child.getNodeName().getLocalName()))
                .findFirst()
                .orElse(null);
    }

    private static String text(final XdmNode node) {
        if (node == null) {
            return null;
        }
        final String text = node.getStringValue().strip();
        return text.isEmpty()
                ? null
                : text;
    }

    // Joins the parts of several events in order; null where none of them has the part
    private static String joined(final Stream<String> parts) {
        final List<String> listed = parts.toList();
        if (listed.stream().allMatch(part -> part == null)) {
            return null;
        }
        return listed.stream()
                .map(part -> part == null
                        ? "-"
                        : part)
                .collect(Collectors.joining(EVENT_SEPARATOR));
    }


    // --------------------------------------------------------------------------------


    /// A stream's records grouped by mapping.
    ///
    /// @param mappings    The mappings, in the order each first appears in the stream.
    /// @param keyByRecord The key of each record's mapping, by record number.
    public record Mapped(List<ReviewedMapping> mappings, Map<Integer, String> keyByRecord) {

        /// @param record A record of the stream.
        /// @param key    A mapping's key.
        /// @return Whether the record is of the mapping.
        public boolean isOf(final ReviewedRecord record, final String key) {
            return key != null && key.equals(keyByRecord.get(record.getNumber()));
        }
    }

    /// What one record became, as far as grouping goes.
    ///
    /// @param outcome      What it became.
    /// @param typeId       Its events' TypeIds, joined; null for none.
    /// @param action       Its events' schema actions, joined; null where it became no event.
    /// @param eventOutcome Its events' outcomes, joined; null where it became no event.
    /// @param reason       Why it was skipped, or the problem that left it as nothing; otherwise null.
    record Shape(RecordOutcome outcome, String typeId, String action, String eventOutcome, String reason) {

        /// @return What the records of one mapping share. A record that became nothing is grouped whatever
        ///         its problem.
        String key() {
            return String.join(KEY_SEPARATOR,
                    outcome.name(),
                    String.valueOf(typeId),
                    String.valueOf(action),
                    String.valueOf(eventOutcome),
                    outcome == RecordOutcome.SKIPPED
                            ? String.valueOf(reason)
                            : "");
        }
    }

    // One event of a record's output
    private record Event(String typeId, String action, String outcome) {

    }

    // Gathers a mapping's records
    private static final class Builder {

        private final Shape shape;
        private final List<ReviewedRecord> records = new ArrayList<>();

        private Builder(final Shape shape) {
            this.shape = shape;
        }

        private void add(final ReviewedRecord record) {
            records.add(record);
        }

        private ReviewedMapping build() {
            final boolean seenKnown = records.stream().anyMatch(record -> record.getSeenByAi() != null);
            final int seen = (int) records.stream()
                    .filter(record -> Boolean.TRUE.equals(record.getSeenByAi()))
                    .count();
            final int fellShort = (int) records.stream()
                    .filter(record -> !record.getShortfalls().isEmpty())
                    .count();
            final Set<String> shortfalls = new LinkedHashSet<>();
            records.forEach(record -> shortfalls.addAll(record.getShortfalls()));
            return new ReviewedMapping(shape.key(),
                    shape.outcome(),
                    shape.typeId(),
                    shape.action(),
                    shape.eventOutcome(),
                    shape.reason(),
                    records.size(),
                    seenKnown
                            ? seen
                            : null,
                    fellShort,
                    List.copyOf(shortfalls),
                    examples());
        }

        // The records sent when the mapping is marked: those the AI wasn't shown first, as those are where a
        // translation that fits its sample goes wrong, then those it was; listed in stream order
        private List<Integer> examples() {
            return Stream.concat(
                            records.stream().filter(record -> !Boolean.TRUE.equals(record.getSeenByAi())),
                            records.stream().filter(record -> Boolean.TRUE.equals(record.getSeenByAi())))
                    .limit(ReviewedMapping.MOST_EXAMPLES)
                    .map(ReviewedRecord::getNumber)
                    .sorted()
                    .toList();
        }
    }
}
