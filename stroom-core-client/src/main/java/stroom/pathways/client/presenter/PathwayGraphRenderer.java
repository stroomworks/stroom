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

import stroom.pathways.client.presenter.PathwayLayout.Size;
import stroom.widget.util.client.HtmlBuilder;
import stroom.widget.util.client.HtmlBuilder.Attribute;

import com.google.gwt.safehtml.shared.SafeHtml;

/**
 * What goes around a pathway drawing painted on a {@link PathwayCanvas}: the box that scrolls, the box
 * inside it carrying the drawing's scaled size, and the key and zoom buttons over it. Also lays the
 * model out, as {@link #layout}, and lays a step of it out in the same box, by {@link #relay}.
 */
class PathwayGraphRenderer {

    private static final String ZOOM_IN_ID = "pathwayZoomIn";
    private static final String ZOOM_OUT_ID = "pathwayZoomOut";
    private static final String ZOOM_FIT_ID = "pathwayZoomFit";
    private static final String KEY_ID = "pathwayKeyToggle";
    private static final String KEY_SHOWN_CLASS = "pathway-graph-key--shown";

    // Whether the key is open in the frame on the screen, which only building the frame again changes.
    private boolean drawnLegend;
    // The layout of the drawing on the screen: the box a step taken in place is laid out in, rather
    // than in a box of its own, and which part of that box the model came to. Null while there is no
    // drawing.
    private PathwayLayout drawn;

    /**
     * Which part of the drawing the model is in. What the view fits to the panel and centres, rather
     * than the drawing's own size — the two part company because the drawing keeps its box while the
     * model within it shrinks.
     */
    public DrawnArea drawnArea() {
        return drawn == null
                ? null
                : drawn.area();
    }

    /**
     * Acts on a click on one of the drawing's own buttons.
     *
     * @param id       the id of the element clicked, or of the nearest parent carrying one.
     * @param controls what the button can ask the view around the drawing to do.
     * @return whether the click was on one of the drawing's buttons, in which case it was not a click
     * on the drawing itself.
     */
    public boolean onControl(final String id, final PathwayControls controls) {
        if (ZOOM_IN_ID.equals(id)) {
            controls.zoomIn();
        } else if (ZOOM_OUT_ID.equals(id)) {
            controls.zoomOut();
        } else if (ZOOM_FIT_ID.equals(id)) {
            controls.zoomToExtent();
        } else if (KEY_ID.equals(id)) {
            controls.toggleLegend();
        } else {
            return false;
        }
        return true;
    }

    /**
     * Lays the model out in a box of its own and builds what goes around the drawing: the box that
     * scrolls, empty but for the box carrying the scaled size, and the key and zoom buttons over it.
     */
    SafeHtml renderFrame(final RenderRequest request) {
        final PathwayLayout layout = lay(request);
        if (layout == null) {
            return new HtmlBuilder().toSafeHtml();
        }
        return frame(layout.size(), request.isLegendVisible());
    }

    /**
     * The layout of the drawing last made, or null where there is none.
     */
    PathwayLayout layout() {
        return drawn;
    }

    /**
     * Lays the model out in the box the drawing on the screen already has, and takes that as the
     * drawing's layout. Null where there is no model, or where the key is to be open or shut when it
     * is not, which only building the frame again changes.
     */
    PathwayLayout relay(final RenderRequest request) {
        if (PathwayLayout.root(request) == null || request.isLegendVisible() != drawnLegend) {
            return null;
        }
        drawn = new PathwayLayout(request, drawn == null
                ? null
                : drawn.size());
        return drawn;
    }

    private PathwayLayout lay(final RenderRequest request) {
        drawnLegend = request.isLegendVisible();
        drawn = PathwayLayout.root(request) == null
                ? null
                : new PathwayLayout(request, null);
        return drawn;
    }

    private SafeHtml frame(final Size size, final boolean legend) {
        final HtmlBuilder hb = new HtmlBuilder();
        hb.div(d -> d.div("",
                        Attribute.className("pathway-graph-sizer"),
                        Attribute.style(style(size))),
                Attribute.className("pathway pathway-graph"));
        // Beside the drawing rather than inside it, so it stays put while the drawing is scrolled and
        // is not scaled along with it when the view is zoomed.
        appendKey(hb, legend);
        appendZoom(hb);
        return hb.toSafeHtml();
    }

    // Over the drawing at the bottom right, where a map puts them. Ids rather than a class, because
    // the drawing is rebuilt as one piece of html and the view around it finds a button by id.
    private void appendZoom(final HtmlBuilder hb) {
        hb.div(zoom -> {
            zoom.div("+", Attribute.className("pathway-graph-control"),
                    Attribute.id(ZOOM_IN_ID), Attribute.title("Zoom in"));
            zoom.div("\u2212", Attribute.className("pathway-graph-control"),
                    Attribute.id(ZOOM_OUT_ID), Attribute.title("Zoom out"));
            zoom.div("⤢", Attribute.className("pathway-graph-control"),
                    Attribute.id(ZOOM_FIT_ID), Attribute.title("Fit the whole model in the panel"));
        }, Attribute.className("pathway-graph-controls pathway-graph-zoom"));
    }

    // What the colours mean, kept behind a button: it takes a corner of the drawing to say something
    // that only has to be read once. Built from the same numbers the nodes are coloured with, so it
    // cannot come to say something the drawing does not.
    private void appendKey(final HtmlBuilder hb, final boolean visible) {
        hb.div(panel -> {
            appendScale(panel, visible);
            panel.div(controls -> controls.div("i",
                            Attribute.className("pathway-graph-control"),
                            Attribute.id(KEY_ID),
                            Attribute.title("What the colours and sizes mean")),
                    Attribute.className("pathway-graph-controls"));
        }, Attribute.className("pathway-graph-key-panel"));
    }

    private void appendScale(final HtmlBuilder hb, final boolean visible) {
        hb.div(key -> {
//            key.div("Last updated", Attribute.className("pathway-graph-key-title"));
            PathwayLayout.BANDS.forEach(band -> appendSwatch(key, band.colour(), band.ring(), band.label()));
            appendSwatch(key, PathwayLayout.NEVER_CHANGED, PathwayLayout.NEVER_CHANGED_RING, "never changed");
//            key.div("Size shows how many times the node has changed",
//                    Attribute.className("pathway-graph-key-note"));
//            key.div("Line thickness shows how much goes through it, and its colour when that last "
//                    + "happened, on the same scale",
//                    Attribute.className("pathway-graph-key-note"));
        }, Attribute.className(visible
                ? "pathway-graph-key " + KEY_SHOWN_CLASS
                : "pathway-graph-key"));
    }

    private void appendSwatch(final HtmlBuilder hb,
                              final String colour,
                              final String ring,
                              final String label) {
        hb.div(row -> {
            row.div("", Attribute.className("pathway-graph-key-swatch"),
                    Attribute.style("background-color: " + colour + ";"
                                    + " box-shadow: 0 0 0 2px " + ring + ";"));
            row.div(label, Attribute.className("pathway-graph-key-end"));
        }, Attribute.className("pathway-graph-key-scale"));
    }

    private static String style(final Size size) {
        return "width: " + size.width() + "px; height: " + size.height() + "px;";
    }
}
