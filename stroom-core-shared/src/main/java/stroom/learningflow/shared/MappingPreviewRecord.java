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

package stroom.learningflow.shared;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Objects;

/// One record of a stream, run through a learned mapping, as the review screen shows it: the record as
/// received and as parsed, what each part of the mapping read from it, and what it became.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingPreviewRecord {

    @JsonProperty
    private final Integer number;
    @JsonProperty
    private final String raw;
    @JsonProperty
    private final List<MappingPreviewField> fields;
    @JsonProperty
    private final String parsed;
    @JsonProperty
    private final List<MappingPreviewReading> readings;
    @JsonProperty
    private final String kind;
    @JsonProperty
    private final Outcome outcome;
    @JsonProperty
    private final String reason;
    @JsonProperty
    private final String output;
    @JsonProperty
    private final List<MappingPreviewLeaf> leaves;
    @JsonProperty
    private final boolean explained;
    @JsonProperty
    private final String suggestion;
    @JsonProperty
    private final List<String> changed;

    /// @param number    The record's position in the stream, counting from 1.
    /// @param raw       The record as received, where the stream was parsed from text and the record can be
    ///                  found in it; null otherwise.
    /// @param fields    The record's fields, in document order.
    /// @param parsed    The record as parsed, as XML: the record and its ancestors (without their other
    ///                  children), as the stylesheet is given it. Sent back with values changed to try it.
    /// @param readings  What each value, table and the time read from the record, in the
    ///                  mapping's order.
    /// @param kind      The name of the record's kind; null where the mapping has no kinds or no kind matched.
    /// @param outcome   What the record became.
    /// @param reason    Why it was skipped or held; null for an event.
    /// @param output    What the stylesheet wrote for the record, as XML.
    /// @param leaves    The values in the event, each with the slot that wrote it; empty where the
    ///                  record became no event.
    /// @param explained Whether the mapping's reading of the record agrees with what the stylesheet wrote. Where
    ///                  it doesn't, the screen shows the output without linking it to the mapping.
    /// @param suggestion Where the record is not one of the stream's but a copy of one with a value changed,
    ///                   suggested to show what the translation does with values the sample didn't hold, what
    ///                   it tries, e.g. `granted: not in the sample`; null for a record of the stream.
    /// @param changed    The names of the fields changed from the record of the stream it was copied from;
    ///                   empty for a record of the stream.
    @JsonCreator
    public MappingPreviewRecord(@JsonProperty("number") final Integer number,
                                @JsonProperty("raw") final String raw,
                                @JsonProperty("fields") final List<MappingPreviewField> fields,
                                @JsonProperty("parsed") final String parsed,
                                @JsonProperty("readings") final List<MappingPreviewReading> readings,
                                @JsonProperty("kind") final String kind,
                                @JsonProperty("outcome") final Outcome outcome,
                                @JsonProperty("reason") final String reason,
                                @JsonProperty("output") final String output,
                                @JsonProperty("leaves") final List<MappingPreviewLeaf> leaves,
                                @JsonProperty("explained") final Boolean explained,
                                @JsonProperty("suggestion") final String suggestion,
                                @JsonProperty("changed") final List<String> changed) {
        this.number = number;
        this.raw = raw;
        this.fields = fields == null
                ? List.of()
                : List.copyOf(fields);
        this.parsed = parsed;
        this.readings = readings == null
                ? List.of()
                : List.copyOf(readings);
        this.kind = kind;
        this.outcome = outcome;
        this.reason = reason;
        this.output = output;
        this.leaves = leaves == null
                ? List.of()
                : List.copyOf(leaves);
        this.explained = Objects.requireNonNullElse(explained, false);
        this.suggestion = suggestion;
        this.changed = changed == null
                ? List.of()
                : List.copyOf(changed);
    }

    /// @return The record's position in the stream, counting from 1.
    public Integer getNumber() {
        return number;
    }

    /// @return The record as received, where the stream was parsed from text and the record can be
    ///         found in it; null otherwise.
    public String getRaw() {
        return raw;
    }

    /// @return The record's fields, in document order.
    public List<MappingPreviewField> getFields() {
        return fields;
    }

    /// @return The record as parsed, as XML: the record and its ancestors (without their other children), as
    ///         the stylesheet is given it.
    public String getParsed() {
        return parsed;
    }

    /// @return What each value, table and the time read from the record, in the
    ///         mapping's order.
    public List<MappingPreviewReading> getReadings() {
        return readings;
    }

    /// @return The name of the record's kind; null where the mapping has no kinds or no kind matched.
    public String getKind() {
        return kind;
    }

    /// @return What the record became.
    public Outcome getOutcome() {
        return outcome;
    }

    /// @return Why it was skipped or held; null for an event.
    public String getReason() {
        return reason;
    }

    /// @return What the stylesheet wrote for the record, as XML.
    public String getOutput() {
        return output;
    }

    /// @return The values in the event, each with the slot that wrote it; empty where the
    ///         record became no event.
    public List<MappingPreviewLeaf> getLeaves() {
        return leaves;
    }

    /// @return Whether the mapping's reading of the record agrees with what the stylesheet wrote. Where
    ///         it doesn't, the screen shows the output without linking it to the mapping.
    public boolean isExplained() {
        return explained;
    }

    /// @return Where the record is a copy of one of the stream's with a value changed, suggested to show what
    ///         the translation does with values the sample didn't hold, what it tries; null for a record of
    ///         the stream.
    public String getSuggestion() {
        return suggestion;
    }

    /// @return The names of the fields changed from the record of the stream it was copied from; empty for a
    ///         record of the stream.
    public List<String> getChanged() {
        return changed;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingPreviewRecord that = (MappingPreviewRecord) o;
        return Objects.equals(number, that.number)
               && Objects.equals(raw, that.raw)
               && Objects.equals(fields, that.fields)
               && Objects.equals(parsed, that.parsed)
               && Objects.equals(readings, that.readings)
               && Objects.equals(kind, that.kind)
               && outcome == that.outcome
               && Objects.equals(reason, that.reason)
               && Objects.equals(output, that.output)
               && Objects.equals(leaves, that.leaves)
               && explained == that.explained
               && Objects.equals(suggestion, that.suggestion)
               && Objects.equals(changed, that.changed);
    }

    @Override
    public int hashCode() {
        return Objects.hash(number, raw, fields, parsed, readings, kind, outcome, reason, output, leaves, explained,
                suggestion, changed);
    }

    @Override
    public String toString() {
        return "#" + number + " " + outcome + (kind == null
                ? ""
                : " (" + kind + ")");
    }


    // --------------------------------------------------------------------------------


    /// What a record became.
    public enum Outcome {
        /// An event.
        EVENT,
        /// Nothing: its kind declares its records skipped, with a reason.
        SKIPPED,
        /// Nothing yet: something in it is unexpected (a code no table has a row for, a record no kind
        /// matches, a time that can't be read), so serving holds the stream and relearns with it.
        HELD
    }
}
