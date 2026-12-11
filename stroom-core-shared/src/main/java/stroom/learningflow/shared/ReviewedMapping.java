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

import stroom.util.shared.filter.FilterFieldDefinition;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Objects;

/// One thing a translation learned to do, as a person reviewing it reads it: every record of a stream that
/// the translation turned into the same kind of output. For an event that is the same TypeId, the same schema
/// action (e.g. `Authenticate / Logon`) and the same outcome (success or failure); a record that became
/// several events is grouped with the records that became the same events in the same order. Records the
/// translation skipped, marked Unknown or made nothing of are grouped by why.
///
/// It quotes nothing of the stream beyond the values that name the mapping, and is made on request and never
/// stored.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ReviewedMapping {

    /// The most example records a marked mapping sends to the AI.
    public static final int MOST_EXAMPLES = 3;
    /// The most mappings that may be marked at once: as many as fit their examples within the most records a
    /// revision may be shown.
    public static final int MOST_MARKED = ReviseRequest.MOST_RECORDS / MOST_EXAMPLES;

    /// The column and sort field for the TypeId.
    public static final String FIELD_TYPE_ID = "TypeId";
    /// The column and sort field for the schema action.
    public static final String FIELD_ACTION = "Schema action";
    /// The column and sort field for the outcome.
    public static final String FIELD_OUTCOME = "Outcome";
    /// The column and sort field for the number of records.
    public static final String FIELD_RECORDS = "Records";
    /// The column and sort field for whether the AI saw the records.
    public static final String FIELD_SEEN = "Seen by the AI";
    /// The column and sort field for what the checks found.
    public static final String FIELD_CHECKS = "Checks";

    /// What the quick filter matches a bare word against, and what `type:` matches.
    public static final FilterFieldDefinition FIELD_DEF_TYPE_ID = FilterFieldDefinition.defaultField(FIELD_TYPE_ID,
            "type");
    /// What the quick filter matches a bare word against, and what `action:` matches.
    public static final FilterFieldDefinition FIELD_DEF_ACTION = FilterFieldDefinition.defaultField(FIELD_ACTION,
            "action");
    /// What `outcome:` matches: Success or Failure.
    public static final FilterFieldDefinition FIELD_DEF_OUTCOME = FilterFieldDefinition.qualifiedField(
            FIELD_OUTCOME, "outcome");
    /// What `seen:` matches: Yes, Some or No.
    public static final FilterFieldDefinition FIELD_DEF_SEEN = FilterFieldDefinition.qualifiedField(FIELD_SEEN,
            "seen");
    /// What `checks:` matches: Passed or Fell short.
    public static final FilterFieldDefinition FIELD_DEF_CHECKS = FilterFieldDefinition.qualifiedField(FIELD_CHECKS,
            "checks");
    /// Every field the quick filter knows, in the order its help lists them.
    public static final List<FilterFieldDefinition> FIELD_DEFINITIONS = List.of(
            FIELD_DEF_TYPE_ID,
            FIELD_DEF_ACTION,
            FIELD_DEF_OUTCOME,
            FIELD_DEF_SEEN,
            FIELD_DEF_CHECKS);

    /// What `seen:` matches where the AI was shown every record of the mapping.
    public static final String SEEN_ALL = "Yes";
    /// What `seen:` matches where the AI was shown some of the mapping's records.
    public static final String SEEN_SOME = "Some";
    /// What `seen:` matches where the AI was shown none of them, or where that isn't known.
    public static final String SEEN_NONE = "No";
    /// What `checks:` matches where every record met the checks.
    public static final String CHECKS_PASSED = "Passed";
    /// What `checks:` matches where a record fell short of a check.
    public static final String CHECKS_SHORT = "Fell short";

    @JsonProperty
    private final String key;
    @JsonProperty
    private final RecordOutcome outcome;
    @JsonProperty
    private final String typeId;
    @JsonProperty
    private final String schemaAction;
    @JsonProperty
    private final String eventOutcome;
    @JsonProperty
    private final String reason;
    @JsonProperty
    private final int records;
    @JsonProperty
    private final Integer seenByAi;
    @JsonProperty
    private final int fellShort;
    @JsonProperty
    private final List<String> shortfalls;
    @JsonProperty
    private final List<Integer> examples;

    /// @param key          What identifies the mapping among the stream's; the same for the same output, on
    ///                     every request.
    /// @param outcome      What its records became: an event, several, a skip, an Unknown or nothing.
    /// @param typeId       The events' TypeId, those of several events joined in order; null where there is
    ///                     none.
    /// @param schemaAction The events' schema action, e.g. `Authenticate / Logon`, those of several joined in
    ///                     order; null where the records became no event.
    /// @param eventOutcome Success or Failure, as the events say; those of several joined in order; null where
    ///                     the records became no event.
    /// @param reason       Why the records were skipped, or the error that left them as nothing; otherwise
    ///                     null.
    /// @param records      How many records it is.
    /// @param seenByAi     How many of them the AI was shown when it learned the translation; null where that
    ///                     isn't known, because the stream isn't the one it learned from.
    /// @param fellShort    How many of them fell short of at least one of the Learning Flow's record checks.
    /// @param shortfalls   The names of the checks any of them fell short of, each once.
    /// @param examples     The numbers of the records sent to the AI when the mapping is marked as wrong, at
    ///                     most [#MOST_EXAMPLES], in stream order.
    @JsonCreator
    public ReviewedMapping(@JsonProperty("key") final String key,
                           @JsonProperty("outcome") final RecordOutcome outcome,
                           @JsonProperty("typeId") final String typeId,
                           @JsonProperty("schemaAction") final String schemaAction,
                           @JsonProperty("eventOutcome") final String eventOutcome,
                           @JsonProperty("reason") final String reason,
                           @JsonProperty("records") final Integer records,
                           @JsonProperty("seenByAi") final Integer seenByAi,
                           @JsonProperty("fellShort") final Integer fellShort,
                           @JsonProperty("shortfalls") final List<String> shortfalls,
                           @JsonProperty("examples") final List<Integer> examples) {
        this.key = key;
        this.outcome = outcome;
        this.typeId = typeId;
        this.schemaAction = schemaAction;
        this.eventOutcome = eventOutcome;
        this.reason = reason;
        this.records = Objects.requireNonNullElse(records, 0);
        this.seenByAi = seenByAi;
        this.fellShort = Objects.requireNonNullElse(fellShort, 0);
        this.shortfalls = shortfalls == null
                ? List.of()
                : List.copyOf(shortfalls);
        this.examples = examples == null
                ? List.of()
                : List.copyOf(examples);
    }

    /// @return What identifies the mapping among the stream's.
    public String getKey() {
        return key;
    }

    /// @return What its records became.
    public RecordOutcome getOutcome() {
        return outcome;
    }

    /// @return The events' TypeId; null where there is none.
    public String getTypeId() {
        return typeId;
    }

    /// @return The events' schema action, e.g. `Authenticate / Logon`; null where the records became no event.
    public String getSchemaAction() {
        return schemaAction;
    }

    /// @return Success or Failure, as the events say; null where the records became no event.
    public String getEventOutcome() {
        return eventOutcome;
    }

    /// @return Why the records were skipped, or the error that left them as nothing; otherwise null.
    public String getReason() {
        return reason;
    }

    /// @return How many records it is.
    public int getRecords() {
        return records;
    }

    /// @return How many of them the AI was shown; null where that isn't known.
    public Integer getSeenByAi() {
        return seenByAi;
    }

    /// @return How many of them fell short of a record check.
    public int getFellShort() {
        return fellShort;
    }

    /// @return The names of the checks any of them fell short of, each once.
    public List<String> getShortfalls() {
        return shortfalls;
    }

    /// @return The numbers of the records sent to the AI when the mapping is marked as wrong.
    public List<Integer> getExamples() {
        return examples;
    }

    /// Says what the mapping's records became, as its Schema action column, the `action:` filter and its sort
    /// read it: the schema action of its events, or why they became none.
    ///
    /// @return The words.
    public String action() {
        if (outcome == null || outcome == RecordOutcome.NOTHING) {
            return reason == null
                    ? RecordOutcome.NOTHING.getDisplayValue()
                    : RecordOutcome.NOTHING.getDisplayValue() + ": " + reason;
        }
        if (outcome == RecordOutcome.SKIPPED) {
            return reason == null
                    ? outcome.getDisplayValue()
                    : outcome.getDisplayValue() + ": " + reason;
        }
        if (outcome == RecordOutcome.UNKNOWN) {
            return outcome.getDisplayValue();
        }
        return schemaAction == null
                ? ""
                : schemaAction;
    }

    /// Says whether the AI saw the mapping's records, in the words `seen:` matches: [#SEEN_ALL], [#SEEN_SOME]
    /// or [#SEEN_NONE]. Where that isn't known it says none, since nothing says the AI saw them.
    ///
    /// @return The word.
    public String seen() {
        if (seenByAi == null || seenByAi == 0) {
            return SEEN_NONE;
        }
        return seenByAi >= records
                ? SEEN_ALL
                : SEEN_SOME;
    }

    /// @return What the checks found, in the words `checks:` matches: [#CHECKS_PASSED] or [#CHECKS_SHORT].
    public String checks() {
        return fellShort == 0
                ? CHECKS_PASSED
                : CHECKS_SHORT;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final ReviewedMapping that = (ReviewedMapping) o;
        return records == that.records
               && fellShort == that.fellShort
               && Objects.equals(key, that.key)
               && outcome == that.outcome
               && Objects.equals(typeId, that.typeId)
               && Objects.equals(schemaAction, that.schemaAction)
               && Objects.equals(eventOutcome, that.eventOutcome)
               && Objects.equals(reason, that.reason)
               && Objects.equals(seenByAi, that.seenByAi)
               && Objects.equals(shortfalls, that.shortfalls)
               && Objects.equals(examples, that.examples);
    }

    @Override
    public int hashCode() {
        return Objects.hash(key, outcome, typeId, schemaAction, eventOutcome, reason, records, seenByAi, fellShort,
                shortfalls, examples);
    }

    @Override
    public String toString() {
        return "ReviewedMapping{" + key + ", records=" + records + ", seenByAi=" + seenByAi + ", fellShort="
               + fellShort + ", examples=" + examples + '}';
    }
}
