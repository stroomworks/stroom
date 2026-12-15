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

package stroom.pathways.impl;

import stroom.pathways.shared.pathway.PathwayLocks;

/**
 * The locks as they stand at one point in the document &rarr; pathway &rarr; node &rarr; constraint
 * chain. The pathway's, the node's and the constraint's own locks are anded together; the
 * document's are held apart, because a node this trace has just brought in may still learn its
 * constraints when only the document forbids constraint discovery.
 */
record EffectiveLocks(PathwayLocks doc,
                      boolean nodes,
                      boolean constraints,
                      boolean mutation) {

    static EffectiveLocks of(final PathwayLocks doc) {
        return new EffectiveLocks(doc, true, true, true);
    }

    EffectiveLocks and(final PathwayLocks locks) {
        if (locks == null) {
            return this;
        }
        return new EffectiveLocks(doc,
                nodes && locks.isAllowNodeDiscovery(),
                constraints && locks.isAllowConstraintDiscovery(),
                mutation && locks.isAllowConstraintMutation());
    }

    boolean nodeDiscovery() {
        return nodes && doc.isAllowNodeDiscovery();
    }

    boolean constraintDiscovery(final boolean arriving) {
        return constraints && (arriving || doc.isAllowConstraintDiscovery());
    }

    boolean constraintMutation() {
        return mutation && doc.isAllowConstraintMutation();
    }
}
