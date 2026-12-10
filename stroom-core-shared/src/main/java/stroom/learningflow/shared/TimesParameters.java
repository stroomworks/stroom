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
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.util.Objects;

/// Parameters for the event times check: how long after the stream was received an event may be dated.
///
/// The check reports an event dated after its stream arrived, which cannot be right whatever the age of the
/// data: an event cannot have happened after the stream that carries it was received. It catches gross
/// faults that every other check passes, such as a Unix time read in the wrong unit, the wrong field read as
/// the time, or a pattern that reads the wrong digits as the year.
///
/// **There is no lower bound.** An old event is not a wrong one: archives, back-loads, slow feeds and test
/// samples are all old, and a translation must not be refused, or pushed to change a year the record holds,
/// for reading them correctly. Whether a time is the record's own time is for the model review to judge.
///
/// **The time judged** is event-logging's `EventTime/TimeCreated` unless the Learning Flow document names
/// another field. A schema that isn't event-logging keeps its time elsewhere, so where such a document names
/// no field the check doesn't run.
@JsonPropertyOrder({"afterDays", "timeField"})
@JsonInclude(Include.NON_NULL)
public final class TimesParameters extends ScorerParameters {

    /// A day, which is enough for a clock that is slightly ahead, or a stream that took a while to arrive.
    private static final int DEFAULT_AFTER_DAYS = 1;

    @JsonProperty
    private final int afterDays;
    @JsonProperty
    private final String timeField;

    /// @param afterDays How long after the stream was received an event may be dated; null for the default
    ///                  of a day.
    /// @param timeField An XPath, from a record, to the time to judge, e.g. `EventTime/TimeCreated`; null or
    ///                  blank for event-logging's.
    @JsonCreator
    public TimesParameters(@JsonProperty("afterDays") final Integer afterDays,
                           @JsonProperty("timeField") final String timeField) {
        this.afterDays = Objects.requireNonNullElse(afterDays, DEFAULT_AFTER_DAYS);
        this.timeField = timeField == null || timeField.isBlank()
                ? null
                : timeField.trim();
        if (this.afterDays < 0) {
            throw new IllegalArgumentException("The days after the stream was received cannot be negative");
        }
    }

    @Override
    public Check check() {
        return Check.TIMES;
    }

    /// @return How many days after its stream was received an event may be dated.
    public int getAfterDays() {
        return afterDays;
    }

    /// @return The XPath, from a record, to the time to judge; null for event-logging's
    ///         `EventTime/TimeCreated`.
    public String getTimeField() {
        return timeField;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final TimesParameters that = (TimesParameters) o;
        return afterDays == that.afterDays
               && Objects.equals(timeField, that.timeField);
    }

    @Override
    public int hashCode() {
        return Objects.hash(afterDays, timeField);
    }

    @Override
    public String toString() {
        return (timeField == null
                ? ""
                : timeField + " ")
               + "no more than " + afterDays + (afterDays == 1
                       ? " day"
                       : " days") + " after the stream";
    }
}
