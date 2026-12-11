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

package stroom.pathways.shared;

import stroom.docref.DocRef;
import stroom.pathways.shared.pathway.Constraint;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;
import java.util.Objects;

/**
 * Asks for one node of a learnt pathway to be put back as it stood just after one change, restoring
 * it and any deleted nodes above it where they have since been deleted.
 */
@JsonInclude(Include.NON_NULL)
public class RollbackNode {

    @JsonProperty
    private final DocRef docRef;
    @JsonProperty
    private final String name;
    @JsonProperty
    private final String nodeUuid;
    @JsonProperty
    private final Map<String, Constraint> previous;
    @JsonProperty
    private final long toSequence;

    @JsonCreator
    public RollbackNode(@JsonProperty("docRef") final DocRef docRef,
                        @JsonProperty("name") final String name,
                        @JsonProperty("nodeUuid") final String nodeUuid,
                        @JsonProperty("previous") final Map<String, Constraint> previous,
                        @JsonProperty("toSequence") final Long toSequence) {
        this.docRef = docRef;
        this.name = name;
        this.nodeUuid = nodeUuid;
        this.previous = previous;
        this.toSequence = Objects.requireNonNull(toSequence, "toSequence");
    }

    public DocRef getDocRef() {
        return docRef;
    }

    /**
     * The pathway the node belongs to.
     */
    public String getName() {
        return name;
    }

    public String getNodeUuid() {
        return nodeUuid;
    }

    /**
     * The node's constraints as the client last saw them, or none where the node is not in the model,
     * which the model must still hold for the rollback to be made.
     */
    public Map<String, Constraint> getPrevious() {
        return previous;
    }

    /**
     * The change the node is to stand as it did just after.
     */
    public long getToSequence() {
        return toSequence;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final RollbackNode that = (RollbackNode) o;
        return toSequence == that.toSequence &&
               Objects.equals(docRef, that.docRef) &&
               Objects.equals(name, that.name) &&
               Objects.equals(nodeUuid, that.nodeUuid) &&
               Objects.equals(previous, that.previous);
    }

    @Override
    public int hashCode() {
        return Objects.hash(docRef, name, nodeUuid, previous, toSequence);
    }

    @Override
    public String toString() {
        return "RollbackNode{" +
               "docRef=" + docRef +
               ", name=" + name +
               ", nodeUuid=" + nodeUuid +
               ", previous=" + previous +
               ", toSequence=" + toSequence +
               '}';
    }
}
