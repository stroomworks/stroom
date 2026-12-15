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

import stroom.pathways.client.presenter.PathwayLayout.Box;

import org.junit.jupiter.api.Test;

import java.util.function.ToDoubleFunction;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * How a name is cut to the width a painted drawing writes it in, measured here at ten a character, and
 * where beside its node it is written.
 */
class TestPathwayCanvas {

    private static final ToDoubleFunction<String> TEN_EACH = text -> text.length() * 10.0;

    @Test
    void aNameThatFitsIsWrittenWhole() {
        assertThat(PathwayCanvas.cut("short", 50, TEN_EACH)).isEqualTo("short");
        assertThat(PathwayCanvas.cut("", 50, TEN_EACH)).isEmpty();
    }

    @Test
    void aNameTooLongKeepsAsMuchAsFitsWithAnEllipsis() {
        final String cut = PathwayCanvas.cut("abcdefghijklmnop", 110, TEN_EACH);

        assertThat(cut).isEqualTo("abcdefghij…");
        assertThat(TEN_EACH.applyAsDouble(cut)).isLessThanOrEqualTo(110);
    }

    @Test
    void aNameWithRoomForNothingIsAnEllipsis() {
        assertThat(PathwayCanvas.cut("abc", 5, TEN_EACH)).isEqualTo("…");
    }

    @Test
    void aNameStartsSixPastTheRightOfItsBoxOrEndsSixShortOfTheLeftInItsOwnUnits() {
        final Box box = new Box(100, 50, 20);

        assertThat(PathwayCanvas.nameAt(box, false, 40)).isEqualTo(126);
        assertThat(PathwayCanvas.nameAt(box, true, 40)).isEqualTo(54);
        assertThat(PathwayCanvas.nameAt(box, true, 110)).isEqualTo(-16);
    }

    @Test
    void aPointIsRoundedOutToTheDevicePixelBoundaryOnTheOutside() {
        assertThat(PathwayCanvas.device(1.5, 2, 10, 3.3, 1000, false)).isEqualTo(24);
        assertThat(PathwayCanvas.device(1.5, 2, 10, 3.3, 1000, true)).isEqualTo(25);
        assertThat(PathwayCanvas.device(2, 1, 0, 5, 1000, false)).isEqualTo(10);
        assertThat(PathwayCanvas.device(2, 1, 0, 5, 1000, true)).isEqualTo(10);
    }

    @Test
    void theSoftEdgeMarginIsTwoDevicePixelsInTheDrawingsOwnUnits() {
        assertThat(PathwayCanvas.margin(1, 1)).isEqualTo(2);
        assertThat(PathwayCanvas.margin(0.25, 2)).isEqualTo(4);
        assertThat(PathwayCanvas.margin(4, 1)).isEqualTo(0.5);
    }

    @Test
    void aDevicePixelIsHeldWithinTheCanvas() {
        assertThat(PathwayCanvas.device(1, 1, 0, -5, 100, false)).isZero();
        assertThat(PathwayCanvas.device(1, 1, 0, 500, 100, true)).isEqualTo(100);
    }

    @Test
    void aNodeReachesFarEnoughForItsWidestRingAndItsName() {
        final int radius = 26;
        final int widestRing = 5 + 18 + 3;

        assertThat(PathwayCanvas.reach(radius)).isGreaterThanOrEqualTo(radius + widestRing);
        assertThat(PathwayCanvas.reach(radius)).isEqualTo(radius + 6 + 110);
    }
}
