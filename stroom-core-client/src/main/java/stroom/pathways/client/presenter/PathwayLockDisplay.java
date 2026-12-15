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

import stroom.pathways.shared.pathway.PathwayLocks;
import stroom.svg.shared.SvgImage;

import com.google.gwt.dom.client.Element;

/**
 * How a lock button looks, from the locks set at its own level and those inherited from higher in the
 * document &rarr; pathway &rarr; node &rarr; constraint chain.
 *
 * <p>The colour is the level's own doing: unlocked is green, some properties locked is amber, every
 * property locked is red. What comes from above does not change that colour — with one exception: a
 * lock whose every governed property is already denied above does nothing, so it is greyed out. Where a
 * higher layer denies only <em>some</em> of what this level governs, the colour is left alone and an
 * asterisk is overlaid to flag that part of the lock is already in force from above.
 */
public final class PathwayLockDisplay {

    public enum State {
        UNLOCKED,
        PARTIAL,
        FULL,
        OVERRIDDEN
    }

    private static final int PROPERTIES = 3;
    private static final int PROPERTY_CONSTRAINT_MUTATION = 2;
    private static final String FLAGGED_STYLE = "pathways-lock--flagged";

    private PathwayLockDisplay() {
    }

    /**
     * Combines locks down the chain: a property is allowed only where every level allows it. Never
     * null, so it can stand for "nothing above" (all allowed) as readily as for a real ancestor.
     */
    public static PathwayLocks combine(final PathwayLocks... locks) {
        boolean nodeDiscovery = true;
        boolean constraintDiscovery = true;
        boolean constraintMutation = true;
        for (final PathwayLocks lock : locks) {
            if (lock != null) {
                nodeDiscovery = nodeDiscovery && lock.isAllowNodeDiscovery();
                constraintDiscovery = constraintDiscovery && lock.isAllowConstraintDiscovery();
                constraintMutation = constraintMutation && lock.isAllowConstraintMutation();
            }
        }
        return new PathwayLocks(nodeDiscovery, constraintDiscovery, constraintMutation);
    }

    /** Colour/shape for a level that governs all three properties: the document, a pathway or a node. */
    public static State forNode(final PathwayLocks own, final PathwayLocks ancestors) {
        return state(PROPERTIES, selfDenied(own), ancestorDenied(ancestors));
    }

    /** Colour/shape for a constraint, which governs only mutation. */
    public static State forConstraint(final PathwayLocks own, final PathwayLocks ancestors) {
        return state(1,
                denies(own, PROPERTY_CONSTRAINT_MUTATION)
                        ? 1
                        : 0,
                denies(ancestors, PROPERTY_CONSTRAINT_MUTATION)
                        ? 1
                        : 0);
    }

    /**
     * Whether a three-property level (document, pathway or node) has a lock coming in from above that is
     * partial — some but not all of its properties already denied higher up. This is what the asterisk
     * flags. A constraint governs one property, so its upper lock is all-or-nothing and never partial.
     */
    public static boolean partialFromAbove(final PathwayLocks ancestors) {
        final int denied = ancestorDenied(ancestors);
        return denied > 0 && denied < PROPERTIES;
    }

    public static SvgImage icon(final State state) {
        return State.UNLOCKED.equals(state)
                ? SvgImage.UNLOCK
                : SvgImage.LOCKED;
    }

    /**
     * The hover text for a lock button, naming what it locks, how much, and whether part of it is
     * already locked higher up.
     *
     * @param state   how much of the level is locked, from its own locks and those above.
     * @param flagged whether part of what the level governs is already locked higher up.
     * @param what    the name of what the button locks, put at the start of the text.
     * @return the hover text.
     */
    public static String title(final State state, final boolean flagged, final String what) {
        final String base = switch (state) {
            case UNLOCKED -> what + " not locked";
            case PARTIAL -> what + " partly locked";
            case FULL -> what + " locked";
            case OVERRIDDEN -> what + " locked higher up";
        };
        return flagged
                ? base + " (also partly locked higher up)"
                : base;
    }

    /** The colour class, plus the flag class where an upper lock is partial. Space separated. */
    public static String styleNames(final State state, final boolean flagged) {
        return flagged
                ? colourStyle(state) + " " + FLAGGED_STYLE
                : colourStyle(state);
    }

    /** Swaps the colour and flag classes on an element (a toolbar lock button), clearing the others. */
    public static void apply(final Element element, final State state, final boolean flagged) {
        for (final State other : State.values()) {
            element.removeClassName(colourStyle(other));
        }
        element.removeClassName(FLAGGED_STYLE);
        element.addClassName(colourStyle(state));
        if (flagged) {
            element.addClassName(FLAGGED_STYLE);
        }
    }

    private static State state(final int governed, final int selfDenied, final int ancestorDenied) {
        // A lock every one of whose properties is already denied above does nothing, so it is greyed
        // out. This is the only way what comes from above changes the colour.
        if (ancestorDenied >= governed) {
            return State.OVERRIDDEN;
        }
        // Otherwise the colour is the level's own: nothing locked, some locked, or all locked.
        if (selfDenied == 0) {
            return State.UNLOCKED;
        }
        return selfDenied == governed
                ? State.FULL
                : State.PARTIAL;
    }

    private static String colourStyle(final State state) {
        return switch (state) {
            case UNLOCKED -> "pathways-lock--unlocked";
            case PARTIAL -> "pathways-lock--partial";
            case FULL -> "pathways-lock--full";
            case OVERRIDDEN -> "pathways-lock--overridden";
        };
    }

    private static int selfDenied(final PathwayLocks own) {
        int denied = 0;
        for (int property = 0; property < PROPERTIES; property++) {
            if (denies(own, property)) {
                denied++;
            }
        }
        return denied;
    }

    private static int ancestorDenied(final PathwayLocks ancestors) {
        int denied = 0;
        for (int property = 0; property < PROPERTIES; property++) {
            if (denies(ancestors, property)) {
                denied++;
            }
        }
        return denied;
    }

    // 0 node discovery, 1 constraint discovery, 2 constraint mutation. Denied where the lock is set and
    // says false; a lock that is null, or allows the property, denies nothing.
    private static boolean denies(final PathwayLocks locks, final int property) {
        if (locks == null) {
            return false;
        }
        return switch (property) {
            case 0 -> !locks.isAllowNodeDiscovery();
            case 1 -> !locks.isAllowConstraintDiscovery();
            default -> !locks.isAllowConstraintMutation();
        };
    }
}
