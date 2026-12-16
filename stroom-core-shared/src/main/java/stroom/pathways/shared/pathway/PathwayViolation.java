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

package stroom.pathways.shared.pathway;

import stroom.pathways.shared.otel.trace.NanoTime;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * One change a trace tried to make to a learnt model that a lock refused, so the attempt was voided
 * rather than applied. The counterpart to {@link PathwayMutation}: a mutation is a change that happened,
 * a violation is a change that was stopped.
 *
 * <p>Carries enough to say what was tried and why it failed: which trace reached the model, when, where
 * in the model the attempt landed, what the constraint held at the time against what the trace tried to
 * put there, and which lock refused it.
 */
@JsonInclude(Include.NON_NULL)
public class PathwayViolation {

    // The names the grid sorts by, shared so the column clicked and the field ordered on cannot drift.
    public static final String FIELD_TIME = "Time";
    public static final String FIELD_DENIED_LOCK = "Denied";
    public static final String FIELD_TYPE = "Change";
    public static final String FIELD_PATH = "Node";
    public static final String FIELD_CONSTRAINT = "Constraint";
    public static final String FIELD_CURRENT_VALUE = "Was";
    public static final String FIELD_ATTEMPTED_VALUE = "Tried";
    public static final String FIELD_TRACE_ID = "Trace";
    public static final String FIELD_SPAN_ID = "Span";

    /**
     * The sequence of the last mutation applied to the pathway when this violation was generated, so the
     * model it was refused against can be found. Unlike {@link PathwayMutation#getSequence()} this is not
     * this violation's own place among the others, which is {@link #number}; it is the model's version at
     * the moment of the attempt, and several violations can share it.
     */
    @JsonProperty
    private final long sequence;
    /** When the attempt was processed, i.e. when the model refused the trace. */
    @JsonProperty
    private final NanoTime time;
    /** When the trace itself ran, as against {@link #time}, which is when the model refused it. */
    @JsonProperty
    private final NanoTime traceTime;
    /**
     * Which trace store the trace came from, as a position in the source list on {@link Paths}, or -1
     * where it arrived without one. Recorded rather than looked up: a store can later be pointed at a
     * different pathways document, and what it already tried against this one stays behind.
     */
    @JsonProperty
    private final int source;
    @JsonProperty
    private final String traceId;
    @JsonProperty
    private final String spanId;
    /** The node the attempt landed on, named from the root down. Empty for the pathway itself. */
    @JsonProperty
    private final List<String> nodePath;
    /** The node the attempt landed on, kept so it can be found again by the identity it had. */
    @JsonProperty
    private final String nodeUuid;
    /** Which constraint was tried, or null where the attempt was to the node rather than a constraint. */
    @JsonProperty
    private final String constraint;
    /** The change that would have been made had the lock allowed it. */
    @JsonProperty
    private final MutationType attemptedType;
    /** Whether the constraint would be optional once the attempted change had been made. */
    @JsonProperty
    private final boolean optional;
    /** What the constraint held when the attempt was refused, or null where it held nothing. */
    @JsonProperty
    private final ConstraintValue currentValue;
    /** The value the trace tried to introduce, or null where the attempt added no value. */
    @JsonProperty
    private final ConstraintValue attemptedValue;
    /** Which lock refused the change. */
    @JsonProperty
    private final DeniedLock deniedLock;
    /**
     * This violation's own number among its pathway's violations, rising in the order they were written.
     * Taken from where it is stored rather than stored in it, so 0 until it has been read back.
     */
    @JsonProperty
    private final long number;

    @JsonCreator
    public PathwayViolation(@JsonProperty("sequence") final Long sequence,
                            @JsonProperty("time") final NanoTime time,
                            @JsonProperty("traceTime") final NanoTime traceTime,
                            @JsonProperty("source") final Integer source,
                            @JsonProperty("traceId") final String traceId,
                            @JsonProperty("spanId") final String spanId,
                            @JsonProperty("nodePath") final List<String> nodePath,
                            @JsonProperty("nodeUuid") final String nodeUuid,
                            @JsonProperty("constraint") final String constraint,
                            @JsonProperty("attemptedType") final MutationType attemptedType,
                            @JsonProperty("optional") final Boolean optional,
                            @JsonProperty("currentValue") final ConstraintValue currentValue,
                            @JsonProperty("attemptedValue") final ConstraintValue attemptedValue,
                            @JsonProperty("deniedLock") final DeniedLock deniedLock,
                            @JsonProperty("number") final Long number) {
        this.sequence = Objects.requireNonNullElse(sequence, 0L);
        this.time = time;
        this.traceTime = traceTime;
        this.source = Objects.requireNonNullElse(source, -1);
        this.traceId = traceId;
        this.spanId = spanId;
        this.nodePath = nodePath;
        this.nodeUuid = nodeUuid;
        this.constraint = constraint;
        this.attemptedType = attemptedType;
        this.optional = Objects.requireNonNullElse(optional, false);
        this.currentValue = currentValue;
        this.attemptedValue = attemptedValue;
        this.deniedLock = deniedLock;
        this.number = Objects.requireNonNullElse(number, 0L);
    }

    /**
     * Orders violations by one of the columns a grid offers, or by time where the name is not one of
     * them. Here rather than beside either caller because both the reader and the view sort by the same
     * names and must agree on what they mean. Ordered by time rather than by sequence, which here is the
     * model's version and not unique to a violation.
     */
    public static Comparator<PathwayViolation> comparator(final String field, final boolean descending) {
        final Comparator<PathwayViolation> comparator = switch (field == null
                ? ""
                : field) {
            case FIELD_TIME -> Comparator.comparing(PathwayViolation::getTime,
                    Comparator.nullsFirst(Comparator.naturalOrder()));
            case FIELD_DENIED_LOCK -> text(v -> v.getDeniedLock() == null
                    ? null
                    : v.getDeniedLock().getDisplayValue());
            case FIELD_TYPE -> text(v -> v.getAttemptedType() == null
                    ? null
                    : v.getAttemptedType().getDisplayValue());
            case FIELD_PATH -> text(v -> v.getNodePath() == null
                    ? null
                    : String.join(" / ", v.getNodePath()));
            case FIELD_CONSTRAINT -> text(PathwayViolation::getConstraint);
            case FIELD_CURRENT_VALUE -> text(v -> asText(v.getCurrentValue()));
            case FIELD_ATTEMPTED_VALUE -> text(v -> asText(v.getAttemptedValue()));
            case FIELD_TRACE_ID -> text(PathwayViolation::getTraceId);
            case FIELD_SPAN_ID -> text(PathwayViolation::getSpanId);
            default -> Comparator.comparing(PathwayViolation::getTime,
                    Comparator.nullsFirst(Comparator.naturalOrder()));
        };
        return descending
                ? comparator.reversed()
                : comparator;
    }

    private static Comparator<PathwayViolation> text(final Function<PathwayViolation, String> value) {
        return Comparator.comparing(value, Comparator.nullsFirst(String.CASE_INSENSITIVE_ORDER));
    }

    private static String asText(final ConstraintValue value) {
        return value == null
                ? null
                : value.toString();
    }

    /**
     * The same violation, stamped with the model's version at the attempt and attributed to the store its
     * trace came from. Used when writing, where both are known.
     */
    public PathwayViolation withSequence(final long sequence, final int source) {
        return new PathwayViolation(sequence, time, traceTime, source, traceId, spanId, nodePath,
                nodeUuid, constraint, attemptedType, optional, currentValue, attemptedValue, deniedLock, number);
    }

    /**
     * The same violation with its own number among its pathway's violations. Used when reading, where the
     * number is the one it is stored under.
     */
    public PathwayViolation withNumber(final long number) {
        return new PathwayViolation(sequence, time, traceTime, source, traceId, spanId, nodePath,
                nodeUuid, constraint, attemptedType, optional, currentValue, attemptedValue, deniedLock, number);
    }

    public long getSequence() {
        return sequence;
    }

    public NanoTime getTime() {
        return time;
    }

    public NanoTime getTraceTime() {
        return traceTime;
    }

    /**
     * Where the trace came from, as a position in the source list on {@link Paths}, or -1 where it
     * arrived without one.
     */
    public int getSource() {
        return source;
    }

    public String getTraceId() {
        return traceId;
    }

    public String getSpanId() {
        return spanId;
    }

    public List<String> getNodePath() {
        return nodePath;
    }

    public String getNodeUuid() {
        return nodeUuid;
    }

    public String getConstraint() {
        return constraint;
    }

    public MutationType getAttemptedType() {
        return attemptedType;
    }

    public boolean isOptional() {
        return optional;
    }

    public ConstraintValue getCurrentValue() {
        return currentValue;
    }

    public ConstraintValue getAttemptedValue() {
        return attemptedValue;
    }

    public DeniedLock getDeniedLock() {
        return deniedLock;
    }

    public long getNumber() {
        return number;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final PathwayViolation that = (PathwayViolation) o;
        return sequence == that.sequence
               && Objects.equals(time, that.time)
               && Objects.equals(traceTime, that.traceTime)
               && source == that.source
               && Objects.equals(traceId, that.traceId)
               && Objects.equals(spanId, that.spanId)
               && Objects.equals(nodePath, that.nodePath)
               && Objects.equals(nodeUuid, that.nodeUuid)
               && Objects.equals(constraint, that.constraint)
               && attemptedType == that.attemptedType
               && optional == that.optional
               && Objects.equals(currentValue, that.currentValue)
               && Objects.equals(attemptedValue, that.attemptedValue)
               && deniedLock == that.deniedLock
               && number == that.number;
    }

    @Override
    public int hashCode() {
        return Objects.hash(sequence, time, traceTime, source, traceId, spanId, nodePath, nodeUuid,
                constraint, attemptedType, optional, currentValue, attemptedValue, deniedLock, number);
    }

    @Override
    public String toString() {
        return deniedLock + " " + attemptedType + " " + nodePath + (constraint == null
                ? ""
                : " " + constraint) + " " + currentValue + " -> " + attemptedValue;
    }
}
