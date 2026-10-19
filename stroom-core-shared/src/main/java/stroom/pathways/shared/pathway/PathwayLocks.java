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

import stroom.util.shared.AbstractBuilder;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * Whether a learnt model may still grow and move at one point in the
 * {@link stroom.pathways.shared.PathwaysDoc} &rarr; {@link Pathway} &rarr; {@link PathNode} &rarr;
 * {@link Constraint} chain. One of these hangs off each level, so learning can be frozen for a whole
 * document, a single pathway, a single node, or a single constraint.
 *
 * <p>Three locks, two kinds. <em>Discovery</em> is whether something new may appear — a node the model
 * has not seen, or a constraint it has not held. <em>Mutation</em> is whether a constraint already
 * there may move, loosening to admit a value it did not before. There is no node-mutation lock: a node
 * holds nothing of its own beyond its constraints.
 *
 * <p>Each lock is a plain boolean defaulting to true (allowed) — a lock says something only by being
 * set false. The locks anded along the chain decide what a trace may do, so a false anywhere above
 * holds however the levels below are set.
 *
 * <p>Only {@link #allowConstraintMutation} means anything on a {@link Constraint}: a constraint holds
 * no nodes and discovers nothing, so the other two are ignored when it is consulted during processing
 * and are not stored for it.
 */
@JsonInclude(Include.NON_NULL)
public class PathwayLocks {

    private static final boolean DEFAULT_ALLOW = true;

    @JsonProperty
    private final boolean allowNodeDiscovery;
    @JsonProperty
    private final boolean allowConstraintDiscovery;
    @JsonProperty
    private final boolean allowConstraintMutation;

    @JsonCreator
    public PathwayLocks(@JsonProperty("allowNodeDiscovery") final Boolean allowNodeDiscovery,
                        @JsonProperty("allowConstraintDiscovery") final Boolean allowConstraintDiscovery,
                        @JsonProperty("allowConstraintMutation") final Boolean allowConstraintMutation) {
        // Absent in stored JSON means the lock was never set, which is the same as allowing it.
        this.allowNodeDiscovery = Objects.requireNonNullElse(allowNodeDiscovery, DEFAULT_ALLOW);
        this.allowConstraintDiscovery = Objects.requireNonNullElse(allowConstraintDiscovery, DEFAULT_ALLOW);
        this.allowConstraintMutation = Objects.requireNonNullElse(allowConstraintMutation, DEFAULT_ALLOW);
    }

    public boolean isAllowNodeDiscovery() {
        return allowNodeDiscovery;
    }

    public boolean isAllowConstraintDiscovery() {
        return allowConstraintDiscovery;
    }

    public boolean isAllowConstraintMutation() {
        return allowConstraintMutation;
    }

    /**
     * Whether any lock is engaged, i.e. any permission is denied. What a lock button shows its set
     * indication from. A constraint's discovery locks are always allowed, so for one this comes down to
     * its mutation lock.
     */
    public boolean isAnyLocked() {
        return !allowNodeDiscovery || !allowConstraintDiscovery || !allowConstraintMutation;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final PathwayLocks that = (PathwayLocks) o;
        return allowNodeDiscovery == that.allowNodeDiscovery
               && allowConstraintDiscovery == that.allowConstraintDiscovery
               && allowConstraintMutation == that.allowConstraintMutation;
    }

    @Override
    public int hashCode() {
        return Objects.hash(allowNodeDiscovery, allowConstraintDiscovery, allowConstraintMutation);
    }

    @Override
    public String toString() {
        return "PathwayLocks{" +
               "allowNodeDiscovery=" + allowNodeDiscovery +
               ", allowConstraintDiscovery=" + allowConstraintDiscovery +
               ", allowConstraintMutation=" + allowConstraintMutation +
               '}';
    }

    public Builder copy() {
        return new Builder(this);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder extends AbstractBuilder<PathwayLocks, Builder> {

        private boolean allowNodeDiscovery = DEFAULT_ALLOW;
        private boolean allowConstraintDiscovery = DEFAULT_ALLOW;
        private boolean allowConstraintMutation = DEFAULT_ALLOW;

        private Builder() {
        }

        private Builder(final PathwayLocks locks) {
            this.allowNodeDiscovery = locks.allowNodeDiscovery;
            this.allowConstraintDiscovery = locks.allowConstraintDiscovery;
            this.allowConstraintMutation = locks.allowConstraintMutation;
        }

        public Builder allowNodeDiscovery(final boolean allowNodeDiscovery) {
            this.allowNodeDiscovery = allowNodeDiscovery;
            return self();
        }

        public Builder allowConstraintDiscovery(final boolean allowConstraintDiscovery) {
            this.allowConstraintDiscovery = allowConstraintDiscovery;
            return self();
        }

        public Builder allowConstraintMutation(final boolean allowConstraintMutation) {
            this.allowConstraintMutation = allowConstraintMutation;
            return self();
        }

        @Override
        protected Builder self() {
            return this;
        }

        @Override
        public PathwayLocks build() {
            return new PathwayLocks(
                    allowNodeDiscovery,
                    allowConstraintDiscovery,
                    allowConstraintMutation);
        }
    }
}
