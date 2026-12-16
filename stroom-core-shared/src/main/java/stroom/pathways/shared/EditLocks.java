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
import stroom.pathways.shared.pathway.PathwayLocks;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * Asks for the locks of a learnt pathway, of one of its nodes, or of one constraint of a node to be
 * set.
 */
@JsonInclude(Include.NON_NULL)
public class EditLocks {

    @JsonProperty
    private final DocRef docRef;
    @JsonProperty
    private final String name;
    @JsonProperty
    private final String nodeUuid;
    @JsonProperty
    private final String constraint;
    @JsonProperty
    private final PathwayLocks locks;

    @JsonCreator
    public EditLocks(@JsonProperty("docRef") final DocRef docRef,
                     @JsonProperty("name") final String name,
                     @JsonProperty("nodeUuid") final String nodeUuid,
                     @JsonProperty("constraint") final String constraint,
                     @JsonProperty("locks") final PathwayLocks locks) {
        this.docRef = docRef;
        this.name = name;
        this.nodeUuid = nodeUuid;
        this.constraint = constraint;
        this.locks = locks;
    }

    public DocRef getDocRef() {
        return docRef;
    }

    /**
     * The pathway whose locks, or whose node's locks, are set.
     */
    public String getName() {
        return name;
    }

    /**
     * The node whose locks, or whose constraint's locks, are set. Null to set the pathway's locks.
     */
    public String getNodeUuid() {
        return nodeUuid;
    }

    /**
     * The name of the constraint whose locks are set. Null to set the node's locks.
     */
    public String getConstraint() {
        return constraint;
    }

    public PathwayLocks getLocks() {
        return locks;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final EditLocks that = (EditLocks) o;
        return Objects.equals(docRef, that.docRef) &&
               Objects.equals(name, that.name) &&
               Objects.equals(nodeUuid, that.nodeUuid) &&
               Objects.equals(constraint, that.constraint) &&
               Objects.equals(locks, that.locks);
    }

    @Override
    public int hashCode() {
        return Objects.hash(docRef, name, nodeUuid, constraint, locks);
    }

    @Override
    public String toString() {
        return "EditLocks{" +
               "docRef=" + docRef +
               ", name=" + name +
               ", nodeUuid=" + nodeUuid +
               ", constraint=" + constraint +
               ", locks=" + locks +
               '}';
    }
}
