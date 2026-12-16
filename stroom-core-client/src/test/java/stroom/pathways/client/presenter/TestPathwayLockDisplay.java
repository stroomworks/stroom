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

package stroom.pathways.client.presenter;

import stroom.pathways.client.presenter.PathwayLockDisplay.State;
import stroom.pathways.shared.pathway.PathwayLocks;
import stroom.svg.shared.SvgImage;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How a lock button looks from the locks at its own level and those coming down from above.
 */
class TestPathwayLockDisplay {

    private static final PathwayLocks ALLOWED = locks(true, true, true);
    private static final PathwayLocks NODE_DISCOVERY = locks(false, true, true);
    private static final PathwayLocks CONSTRAINT_DISCOVERY = locks(true, false, true);
    private static final PathwayLocks MUTATION = locks(true, true, false);
    private static final PathwayLocks BOTH_DISCOVERIES = locks(false, false, true);
    private static final PathwayLocks ALL = locks(false, false, false);

    @Test
    void combiningNothingAllowsEverything() {
        assertThat(PathwayLockDisplay.combine()).isEqualTo(ALLOWED);
        assertThat(PathwayLockDisplay.combine(null, null)).isEqualTo(ALLOWED);
        assertThat(PathwayLockDisplay.combine(locks(null, null, null), null)).isEqualTo(ALLOWED);
    }

    @Test
    void combiningDeniesAPropertyAnyLevelDeniesAndKeepsEachPropertyApart() {
        assertThat(PathwayLockDisplay.combine(NODE_DISCOVERY, ALLOWED, null)).isEqualTo(NODE_DISCOVERY);
        assertThat(PathwayLockDisplay.combine(ALLOWED, CONSTRAINT_DISCOVERY)).isEqualTo(CONSTRAINT_DISCOVERY);
        assertThat(PathwayLockDisplay.combine(null, MUTATION, ALLOWED)).isEqualTo(MUTATION);
        assertThat(PathwayLockDisplay.combine(NODE_DISCOVERY, CONSTRAINT_DISCOVERY)).isEqualTo(BOTH_DISCOVERIES);
        assertThat(PathwayLockDisplay.combine(BOTH_DISCOVERIES, MUTATION)).isEqualTo(ALL);
        assertThat(PathwayLockDisplay.combine(MUTATION, MUTATION)).isEqualTo(MUTATION);
    }

    @Test
    void aNodeIsColouredByItsOwnLocksUnlessEverythingIsDeniedAbove() {
        assertThat(PathwayLockDisplay.forNode(null, null)).isEqualTo(State.UNLOCKED);
        assertThat(PathwayLockDisplay.forNode(ALLOWED, ALLOWED)).isEqualTo(State.UNLOCKED);
        assertThat(PathwayLockDisplay.forNode(MUTATION, null)).isEqualTo(State.PARTIAL);
        assertThat(PathwayLockDisplay.forNode(BOTH_DISCOVERIES, null)).isEqualTo(State.PARTIAL);
        assertThat(PathwayLockDisplay.forNode(ALL, null)).isEqualTo(State.FULL);

        assertThat(PathwayLockDisplay.forNode(null, BOTH_DISCOVERIES)).isEqualTo(State.UNLOCKED);
        assertThat(PathwayLockDisplay.forNode(NODE_DISCOVERY, MUTATION)).isEqualTo(State.PARTIAL);
        assertThat(PathwayLockDisplay.forNode(ALL, CONSTRAINT_DISCOVERY)).isEqualTo(State.FULL);

        assertThat(PathwayLockDisplay.forNode(null, ALL)).isEqualTo(State.OVERRIDDEN);
        assertThat(PathwayLockDisplay.forNode(MUTATION, ALL)).isEqualTo(State.OVERRIDDEN);
        assertThat(PathwayLockDisplay.forNode(ALL, ALL)).isEqualTo(State.OVERRIDDEN);
    }

    @Test
    void aConstraintLooksOnlyAtMutation() {
        assertThat(PathwayLockDisplay.forConstraint(null, null)).isEqualTo(State.UNLOCKED);
        assertThat(PathwayLockDisplay.forConstraint(NODE_DISCOVERY, null)).isEqualTo(State.UNLOCKED);
        assertThat(PathwayLockDisplay.forConstraint(BOTH_DISCOVERIES, null)).isEqualTo(State.UNLOCKED);
        assertThat(PathwayLockDisplay.forConstraint(MUTATION, null)).isEqualTo(State.FULL);
        assertThat(PathwayLockDisplay.forConstraint(ALL, ALLOWED)).isEqualTo(State.FULL);

        assertThat(PathwayLockDisplay.forConstraint(null, MUTATION)).isEqualTo(State.OVERRIDDEN);
        assertThat(PathwayLockDisplay.forConstraint(MUTATION, ALL)).isEqualTo(State.OVERRIDDEN);
        assertThat(PathwayLockDisplay.forConstraint(null, BOTH_DISCOVERIES)).isEqualTo(State.UNLOCKED);
        assertThat(PathwayLockDisplay.forConstraint(MUTATION, BOTH_DISCOVERIES)).isEqualTo(State.FULL);
    }

    @Test
    void aLockFromAboveIsPartialOnlyWhenSomeButNotAllIsDenied() {
        assertThat(PathwayLockDisplay.partialFromAbove(null)).isFalse();
        assertThat(PathwayLockDisplay.partialFromAbove(ALLOWED)).isFalse();
        assertThat(PathwayLockDisplay.partialFromAbove(CONSTRAINT_DISCOVERY)).isTrue();
        assertThat(PathwayLockDisplay.partialFromAbove(BOTH_DISCOVERIES)).isTrue();
        assertThat(PathwayLockDisplay.partialFromAbove(ALL)).isFalse();
    }

    @Test
    void onlyAnUnlockedLevelShowsAnOpenLock() {
        assertThat(PathwayLockDisplay.icon(State.UNLOCKED)).isEqualTo(SvgImage.UNLOCK);
        assertThat(PathwayLockDisplay.icon(State.PARTIAL)).isEqualTo(SvgImage.LOCKED);
        assertThat(PathwayLockDisplay.icon(State.FULL)).isEqualTo(SvgImage.LOCKED);
        assertThat(PathwayLockDisplay.icon(State.OVERRIDDEN)).isEqualTo(SvgImage.LOCKED);
    }

    @Test
    void theTitleAndStylesSayHowMuchIsLockedAndFlagAPartialLockAbove() {
        assertThat(PathwayLockDisplay.title(State.UNLOCKED, false, "Node")).isEqualTo("Node not locked");
        assertThat(PathwayLockDisplay.title(State.PARTIAL, false, "Node")).isEqualTo("Node partly locked");
        assertThat(PathwayLockDisplay.title(State.FULL, false, "Node")).isEqualTo("Node locked");
        assertThat(PathwayLockDisplay.title(State.OVERRIDDEN, false, "Node")).isEqualTo("Node locked higher up");
        assertThat(PathwayLockDisplay.title(State.FULL, true, "Node"))
                .isEqualTo("Node locked (also partly locked higher up)");

        assertThat(PathwayLockDisplay.styleNames(State.UNLOCKED, false)).isEqualTo("pathways-lock--unlocked");
        assertThat(PathwayLockDisplay.styleNames(State.PARTIAL, false)).isEqualTo("pathways-lock--partial");
        assertThat(PathwayLockDisplay.styleNames(State.FULL, false)).isEqualTo("pathways-lock--full");
        assertThat(PathwayLockDisplay.styleNames(State.OVERRIDDEN, false)).isEqualTo("pathways-lock--overridden");
        assertThat(PathwayLockDisplay.styleNames(State.UNLOCKED, true))
                .isEqualTo("pathways-lock--unlocked pathways-lock--flagged");
    }

    private static PathwayLocks locks(final Boolean nodeDiscovery,
                                      final Boolean constraintDiscovery,
                                      final Boolean constraintMutation) {
        return new PathwayLocks(nodeDiscovery, constraintDiscovery, constraintMutation);
    }
}
