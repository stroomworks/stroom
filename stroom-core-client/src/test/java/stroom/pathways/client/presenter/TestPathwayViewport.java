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

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The sums the pathway view zooms and pans by.
 */
class TestPathwayViewport {

    private static final int SLACK = 400;

    @Test
    void thePointUnderThePointerStaysPutWhenZooming() {
        final double view = 123;
        final int scroll = 900;
        final double was = 0.8;
        final double at = PathwayViewport.at(scroll, view, SLACK, was);

        for (final double zoom : new double[]{was * 1.25, was / 1.25, PathwayViewport.MAX_ZOOM}) {
            final int moved = PathwayViewport.scroll(at, zoom, SLACK, view);
            assertThat(PathwayViewport.at(moved, view, SLACK, zoom)).isCloseTo(at, within(1 / zoom));
        }
    }

    @Test
    void aScrollPositionPutsTheSamePointInTheMiddleWhateverTheViewSize() {
        final double x = 250;
        final double zoom = 1.5;
        for (final int across : new int[]{600, 800, 1200}) {
            final int slack = across / 2;
            final int scroll = PathwayViewport.scroll(x, zoom, slack, across / 2.0);
            assertThat(scroll).isEqualTo((int) Math.round(x * zoom));
            assertThat(PathwayViewport.at(scroll, across / 2.0, slack, zoom)).isCloseTo(x, within(0.001));
        }
    }

    @Test
    void zoomIsHeldBetweenItsLimits() {
        assertThat(PathwayViewport.held(0.01)).isEqualTo(PathwayViewport.MIN_ZOOM);
        assertThat(PathwayViewport.held(50)).isEqualTo(PathwayViewport.MAX_ZOOM);
        assertThat(PathwayViewport.held(1.1)).isEqualTo(1.1);
    }

    @Test
    void fittingNeverMagnifies() {
        assertThat(PathwayViewport.fit(1000, 800, 100, 100)).isEqualTo(1);
        assertThat(PathwayViewport.fit(1000, 800, 4000, 1000)).isCloseTo(0.95 * 0.25, within(0.0001));
        assertThat(PathwayViewport.fit(100, 100, 100_000, 100_000)).isEqualTo(PathwayViewport.MIN_ZOOM);
    }

    @Test
    void panningStopsAtTheEdgesOfTheBox() {
        assertThat(PathwayViewport.pan(10, -50, 500)).isZero();
        assertThat(PathwayViewport.pan(480, 50, 500)).isEqualTo(500);
        assertThat(PathwayViewport.pan(200, 30, 500)).isEqualTo(230);
    }
}
