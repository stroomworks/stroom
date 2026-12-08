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

import com.google.gwt.animation.client.AnimationScheduler;
import com.google.gwt.core.client.Scheduler;
import com.google.gwt.dom.client.Element;
import com.google.gwt.dom.client.Style.Unit;
import com.google.gwt.dom.client.Style.Visibility;
import com.google.gwt.user.client.Event;
import com.google.gwt.user.client.ui.HTML;

import java.util.function.Supplier;

/**
 * How a drawing is looked at: how far it is scaled, where it is scrolled to, and moving it by hand.
 *
 * <p>Kept apart from what is drawn because the two have nothing to say to each other, and because
 * holding them together hid the ways they interfere. Scaling has to happen before the scroll is put
 * back, or the scroll lands outside a box that has not grown yet; putting the scroll back has to be
 * told apart from centring, or the two fight; and both have to wait for the browser to lay the
 * drawing out, which it does after the turn the drawing was made in. None of that was said anywhere
 * — it was a property of the order some lines happened to be written in.
 *
 * <p>It is told when a drawing is about to be replaced and when it has been, and it is handed a way of
 * finding the thing to centre on.
 *
 * <p>The drawing is painted on a {@link PathwayCanvas} held over the scrolling element, and a box inside
 * that element carries the drawing's scaled size, so the scrollbars reach as far as the scaled drawing.
 */
class PathwayViewport {

    private static final double ZOOM_STEP = 1.25;
    static final double MIN_ZOOM = 0.2;
    static final double MAX_ZOOM = 3;
    // A little short of filling the panel, so the outermost nodes have somewhere to sit rather than
    // being cut in half by the edge.
    private static final double FIT_MARGIN = 0.95;
    // How many frames the drawing is held back waiting for the panel it goes in to have a size. A
    // handful: the panel is there on the next frame or two in practice, and a drawing kept off the
    // screen indefinitely would be worse than one in the wrong place.
    private static final int FIT_ATTEMPTS = 10;
    private static final String DRAGGING_CLASS = "pathway-dragging";
    // How far the pointer has to move before it counts as a drag rather than a click that wandered.
    private static final int DRAG_THRESHOLD = 3;

    private final HTML panel;
    private final PathwayCanvas canvas;
    // Where the drawing has put the model. Asked rather than given, because fitting is a button press
    // and the answer is different at every step of a replay. Answering null means the whole drawing.
    private Supplier<DrawnArea> area = () -> null;

    private double zoom = 1;
    private int scrollLeft;
    private int scrollTop;
    // Whether the drawing being made is one the reader has not seen, and so opens showing all of
    // itself rather than at the size and place the one before it was left at.
    private boolean fitWanted;
    // Where the drawing was when it was last taken off the screen, which the browser does not keep.
    private int awayLeft;
    private int awayTop;
    private boolean away;
    // Held until a drawing has been centred, so that one whose panel had no width by the time centring
    // ran is centred by the next drawing, even one that keeps the reader's place.
    private boolean centreWanted;
    private boolean dragging;
    private boolean dragged;
    private int dragX;
    private int dragY;
    private boolean paintWanted;

    PathwayViewport(final HTML panel, final PathwayCanvas canvas) {
        this.panel = panel;
        this.canvas = canvas;
        // Showing another tab takes this drawing off the screen altogether, and the browser keeps no
        // scroll for anything it has removed. Put back on the way in rather than redrawn: nothing
        // about the model has changed, only where it was hanging.
        panel.addAttachHandler(event -> {
            if (event.isAttached()) {
                restoreAfterAway();
            } else {
                rememberBeforeAway();
            }
        });
    }

    /**
     * How far the drawing is scaled.
     */
    double scale() {
        return zoom;
    }

    /**
     * Where to ask what part of the drawing the model is in, which is what fitting and centring work
     * from. Given once.
     */
    void setArea(final Supplier<DrawnArea> area) {
        this.area = area == null
                ? () -> null
                : area;
    }

    private void rememberBeforeAway() {
        final Element scroller = scroller();
        if (scroller != null) {
            awayLeft = scroller.getScrollLeft();
            awayTop = scroller.getScrollTop();
            away = true;
        }
    }

    private void restoreAfterAway() {
        if (!away) {
            return;
        }
        away = false;
        final int left = awayLeft;
        final int top = awayTop;
        // The drawing is put back on the screen before the browser has laid it out, so the scrollbars
        // have nowhere to go yet — and it is kept out of sight until they have, so that coming back to
        // a tab does not show the drawing at its top left before moving it.
        hide();
        Scheduler.get().scheduleDeferred(() -> {
            final Element scroller = scroller();
            if (scroller != null) {
                scrollTo(scroller, left, top);
            }
            reveal();
        });
    }

    /**
     * The next drawing opens showing all of itself. For a different model, which may be a different
     * size altogether: the scale set for the last one says nothing about this one, and a reader handed
     * a model they have not seen wants to see what they have been given before anything else.
     *
     * <p>The size it is drawn at is set here as well, so that a drawing which cannot be measured when
     * the moment comes is shown as drawn rather than at whatever suited the model before it.
     */
    void fitOnNextDraw() {
        zoom = 1;
        fitWanted = true;
    }

    void zoomIn() {
        zoomAboutMiddle(ZOOM_STEP);
    }

    void zoomOut() {
        zoomAboutMiddle(1 / ZOOM_STEP);
    }

    /**
     * Scaled about a point on the screen rather than about the middle of the view, so that whatever
     * is under the pointer stays under it. What the wheel and a double click do: the reader is
     * pointing at the thing they want a closer look at, and holding the middle of a view they are not
     * looking at would send it out from under them and leave them chasing it.
     */
    void zoomIn(final int clientX, final int clientY) {
        zoomAbout(ZOOM_STEP, clientX, clientY);
    }

    void zoomOut(final int clientX, final int clientY) {
        zoomAbout(1 / ZOOM_STEP, clientX, clientY);
    }

    /**
     * Remembers where the drawing is scrolled to, before it is replaced by another.
     */
    void beforeDraw() {
        final Element scroller = scroller();
        scrollLeft = scroller == null
                ? 0
                : scroller.getScrollLeft();
        scrollTop = scroller == null
                ? 0
                : scroller.getScrollTop();
    }

    /**
     * @param keepScroll whether the drawing just made is the same model as the one it replaced, in
     *                   which case the reader is left where they were rather than moved.
     * @param centreOn   the part of the drawing to put in the middle, asked for only once there is
     *                   something to measure, or answering null for where the model came to.
     */
    void afterDraw(final boolean keepScroll,
                   final Supplier<DrawnArea> centreOn) {
        final Element scroller = scroller();
        if (scroller != null) {
            onScroll(scroller);
            if (!keepScroll) {
                centreWanted = true;
            }
        }
        if (centreWanted && fitWanted) {
            hide();
            // The held zoom is not applied first: at zoom 1 it would show every name before the fit.
            // The asking is not cleared here: a drawing made before there is a panel to put it in
            // cannot be fitted yet, and what wants fitting has to outlive the attempt that could not.
            fitOrCentre(centreOn, FIT_ATTEMPTS);
            return;
        }

        // Before the scroll is touched: the scrollbars only reach the scaled size once the box
        // carrying it has been resized.
        applyZoom();
        if (scroller != null && keepScroll) {
            scrollTo(scroller, scrollLeft, scrollTop);
        }
        if (centreWanted) {
            hide();
            Scheduler.get().scheduleDeferred(() -> centre(centreOn));
        }
    }

    /**
     * Fits the box the drawing scrolls in to the panel's new size. The same part of the drawing stays
     * in the middle of the view, because a scroll position names the point in the middle whatever size
     * the panel is.
     */
    void resized() {
        final Element scroller = scroller();
        if (scroller == null) {
            return;
        }
        final int left = scroller.getScrollLeft();
        final int top = scroller.getScrollTop();
        applyZoom();
        scrollTo(scroller, left, top);
    }

    // Where a drawing has to be put somewhere before it is worth looking at. The browser paints what
    // was just drawn at the end of this turn, and where it belongs cannot be worked out until it has
    // done that — so a drawing left on show appears at its top left and then jumps, which on a large
    // model is two slow frames and reads as being drawn twice.
    private void hide() {
        panel.getElement().getStyle().setVisibility(Visibility.HIDDEN);
    }

    private void reveal() {
        panel.getElement().getStyle().clearVisibility();
    }

    void startDrag(final int clientX, final int clientY) {
        dragX = clientX;
        dragY = clientY;
        dragging = true;
        dragged = false;
        Event.setCapture(panel.getElement());
        panel.addStyleName(DRAGGING_CLASS);
    }

    void drag(final int clientX, final int clientY) {
        final Element scroller = scroller();
        if (!dragging || scroller == null) {
            return;
        }

        // Dragging moves the drawing with the pointer, so the view moves the opposite way.
        final int dx = dragX - clientX;
        final int dy = dragY - clientY;
        if (Math.abs(dx) > DRAG_THRESHOLD || Math.abs(dy) > DRAG_THRESHOLD) {
            dragged = true;
        }
        scrollTo(scroller,
                pan(scroller.getScrollLeft(), dx, scroller.getScrollWidth() - scroller.getClientWidth()),
                pan(scroller.getScrollTop(), dy, scroller.getScrollHeight() - scroller.getClientHeight()));
        dragX = clientX;
        dragY = clientY;
    }

    void endDrag() {
        if (dragging) {
            dragging = false;
            Event.releaseCapture(panel.getElement());
            panel.removeStyleName(DRAGGING_CLASS);
        }
    }

    /**
     * Whether the gesture that just ended moved the drawing, in which case the click it ends in is
     * not a click on anything. Answers once: asking clears it.
     */
    boolean wasDragged() {
        final boolean was = dragged;
        dragged = false;
        return was;
    }

    /**
     * The whole drawing at once: scaled to whichever of the panel's sides it runs out of first, and
     * put in the middle. Within the same limits as the buttons, so a model far too large to read is
     * shown as small as those will go rather than at a size nothing can be made out at.
     */
    boolean zoomToExtent() {
        final Element scroller = scroller();
        if (scroller == null || spacer() == null) {
            return false;
        }

        // What the model takes up, which is not always the whole drawing: a step taken in place keeps
        // the box the drawing already had, so a model that has shrunk since leaves room in it that
        // nothing is drawn in. Fitted to the box instead, a model that had shrunk would be shown too
        // small and pushed to whichever side of the room it happened to occupy.
        final DrawnArea drawn = area.get();
        final int width = drawn == null
                ? canvas.size().width()
                : drawn.width();
        final int height = drawn == null
                ? canvas.size().height()
                : drawn.height();
        final int across = scroller.getClientWidth();
        final int down = scroller.getClientHeight();
        if (width <= 0 || height <= 0 || across <= 0 || down <= 0) {
            // Nothing laid out to measure yet, and a size worked out from nothing would be no size at
            // all. Said so rather than waiting: a reader pressing the button can press it again, and a
            // drawing being opened is centred instead.
            return false;
        }

        zoom = fit(across, down, width, height);
        applyZoom();
        // After the browser has taken the new size: the scrollbars only reach it once the box carrying
        // it has been laid out again, and the middle is worked out from how far they reach.
        Scheduler.get().scheduleDeferred(() -> centre(null));
        return true;
    }

    /**
     * Puts the part of the drawing this answers in the middle of the view. A drawing shown smaller
     * than it is drawn is first brought up to that size, so what is centred can be read; one zoomed in
     * further than that is left there.
     */
    void focus(final Supplier<DrawnArea> on) {
        if (zoom < 1) {
            zoom = 1;
            applyZoom();
            // After the browser has taken the new size, for the same reason as fitting.
            Scheduler.get().scheduleDeferred(() -> scrollToMiddle(on.get()));
        } else {
            scrollToMiddle(on.get());
        }
    }

    private void scrollToMiddle(final DrawnArea at) {
        if (at != null) {
            scrollToMiddle(at.left() + (at.width() / 2.0), at.top() + (at.height() / 2.0));
        }
    }

    private void scrollToMiddle(final double x, final double y) {
        final Element scroller = scroller();
        if (scroller == null || zoom <= 0) {
            return;
        }
        scrollTo(scroller,
                scroll(x, zoom, slackX(), scroller.getClientWidth() / 2.0),
                scroll(y, zoom, slackY(), scroller.getClientHeight() / 2.0));
    }

    // Whatever was in the middle of the view stays in the middle of it. Scaling moves everything away
    // from the drawing's top left corner, so without an anchor the picture slides out from under the
    // reader towards the corner they are not looking at.
    private void zoomAboutMiddle(final double by) {
        final Element scroller = scroller();
        if (scroller == null) {
            zoom = held(zoom * by);
            applyZoom();
            return;
        }
        zoomAbout(by,
                left(scroller) + (scroller.getClientWidth() / 2),
                top(scroller) + (scroller.getClientHeight() / 2));
    }

    // clientX and clientY name the point on the screen that is to stay where it is.
    private void zoomAbout(final double by, final int clientX, final int clientY) {
        final double was = zoom;
        zoom = held(zoom * by);

        final Element scroller = scroller();
        if (scroller == null || was <= 0) {
            applyZoom();
            return;
        }

        // Where the point falls inside the view, and from that where it falls on the drawing, at the
        // size the drawing is made rather than the size it is shown at.
        final double viewX = clientX - left(scroller);
        final double viewY = clientY - top(scroller);
        final double atX = at(scroller.getScrollLeft(), viewX, slackX(), was);
        final double atY = at(scroller.getScrollTop(), viewY, slackY(), was);

        applyZoom();
        scrollTo(scroller, scroll(atX, zoom, slackX(), viewX), scroll(atY, zoom, slackY(), viewY));
    }

    /**
     * The zoom held between {@link #MIN_ZOOM} and {@link #MAX_ZOOM}.
     */
    static double held(final double zoom) {
        return Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
    }

    /**
     * The zoom that shows a drawing this large whole in a view this large, never larger than the size
     * it is drawn at. Fitting is about a drawing too big to see at once; one that already fits is
     * shown as drawn, in the middle, rather than blown up to fill the panel — a model of a single node
     * would otherwise arrive magnified as far as the zoom goes, which says nothing about it and looks
     * like a fault.
     */
    static double fit(final int across, final int down, final int width, final int height) {
        return Math.max(MIN_ZOOM, Math.min(1,
                FIT_MARGIN * Math.min(across / (double) width, down / (double) height)));
    }

    /**
     * Where on the drawing, in its own units, a point {@code view} along the view falls, with the box
     * scrolled to {@code scroll}. The room to spare is taken off, so that what is worked out is a place
     * on the drawing itself; left in, it would be scaled along with everything else and the view would
     * slide sideways on every step of the zoom.
     */
    static double at(final int scroll, final double view, final int slack, final double zoom) {
        return (scroll + view - slack) / zoom;
    }

    /**
     * The scroll position that puts the point {@code at} on the drawing {@code view} along the view.
     */
    static int scroll(final double at, final double zoom, final int slack, final double view) {
        return (int) Math.round((at * zoom) + slack - view);
    }

    /**
     * The scroll position moved on by {@code by}, stopping at either end of the {@code most} the box
     * can be scrolled.
     */
    static int pan(final int scroll, final int by, final int most) {
        return Math.max(0, Math.min(most, scroll + by));
    }

    // The element's edge in the same space a pointer is reported in, which is the window rather than
    // the page. What is held against the page carries the page's own scroll, so it is taken back off.
    private static int left(final Element element) {
        return element.getAbsoluteLeft() - element.getOwnerDocument().getScrollLeft();
    }

    private static int top(final Element element) {
        return element.getAbsoluteTop() - element.getOwnerDocument().getScrollTop();
    }

    private void applyZoom() {
        final Element spacer = spacer();
        if (spacer == null) {
            return;
        }

        final int width = canvas.size().width();
        final int height = canvas.size().height();
        if (width <= 0 || height <= 0) {
            // Nothing laid out to measure yet. Sizing the box to nothing would leave the drawing with
            // nowhere to scroll, so this waits and asks again rather than settling on zero.
            Scheduler.get().scheduleDeferred(this::applyZoom);
            return;
        }

        // A view's worth of room to spare, half of it each side, with the drawing shown in the middle
        // of it. Without this the box is exactly as big as the drawing, so a drawing smaller than the
        // view — which is what zooming out makes of any of them — has nowhere to scroll to and is held
        // in the top left corner whatever the reader does.
        spacer.getStyle().setWidth((width * zoom) + (slackX() * 2), Unit.PX);
        spacer.getStyle().setHeight((height * zoom) + (slackY() * 2), Unit.PX);
        repaint();
    }

    // How far the drawing is moved over inside the box that holds it, which is half the room to spare
    // and so also the gap between the box's edge and the drawing's.
    private int slackX() {
        final Element scroller = scroller();
        return scroller == null
                ? 0
                : scroller.getClientWidth() / 2;
    }

    private int slackY() {
        final Element scroller = scroller();
        return scroller == null
                ? 0
                : scroller.getClientHeight() / 2;
    }

    // Fitted once there is something to fit it to, and centred as it stands if that never comes.
    //
    // A panel being opened is laid out a moment after what goes in it is drawn, so the first try has
    // nothing to measure. Giving up there puts the drawing on the screen at whatever size it happened
    // to be and then moves it the instant the panel has its own size, which is the flicker a reader
    // sees on opening a tab. Waiting instead costs a frame or two with the drawing still held back,
    // and it arrives in its place.
    private void fitOrCentre(final Supplier<DrawnArea> centreOn, final int attemptsLeft) {
        if (zoomToExtent()) {
            // Answered, so nothing asks again.
            fitWanted = false;
            return;
        }
        // Only where the panel is the thing that is missing. Anything else is not going to arrive by
        // waiting, and the reader would be left looking at nothing.
        final Element scroller = scroller();
        final boolean laidOut = scroller != null
                                && scroller.getClientWidth() > 0
                                && scroller.getClientHeight() > 0;
        if (!laidOut && attemptsLeft > 0) {
            Scheduler.get().scheduleDeferred(() -> fitOrCentre(centreOn, attemptsLeft - 1));
            return;
        }
        applyZoom();
        centre(centreOn);
    }

    private void centre(final Supplier<DrawnArea> centreOn) {
        final Element scroller = scroller();
        if (scroller == null || scroller.getClientWidth() <= 0) {
            // Nothing laid out to measure against yet. Still wanted, so the next draw tries again —
            // and there is nothing to keep out of sight in the meantime.
            reveal();
            return;
        }

        // On the thing asked for rather than on the middle of the drawing. The drawing is only as
        // large as what was placed in it, and a model that reaches further one way than another does
        // not put its root in the middle of that.
        //
        // Nothing asked for falls back to where the model came to, and only to the middle of the box
        // where the drawing cannot say. Centring on the box leaves a model that has shrunk sitting
        // off to one side of the room it was laid out in.
        final DrawnArea on = centreOn == null
                ? null
                : centreOn.get();
        final DrawnArea at = on == null
                ? area.get()
                : on;
        if (at == null) {
            scrollTo(scroller,
                    (scroller.getScrollWidth() - scroller.getClientWidth()) / 2,
                    (scroller.getScrollHeight() - scroller.getClientHeight()) / 2);
        } else {
            scrollToMiddle(at);
        }
        centreWanted = false;
        reveal();
    }

    /**
     * Paints the drawing on the canvas, where that is the one on show, in the next frame at wherever
     * the view has got to by then, and in every frame after it while anything in it is moving; once a
     * frame however many times it is asked for.
     */
    void repaint() {
        if (paintWanted) {
            return;
        }
        paintWanted = true;
        AnimationScheduler.get().requestAnimationFrame(timestamp -> {
            paintWanted = false;
            final Element scroller = scroller();
            if (scroller != null
                && canvas.shown()
                && canvas.paint(zoom, slackX() - scroller.getScrollLeft(), slackY() - scroller.getScrollTop())) {
                repaint();
            }
        }, panel.getElement());
    }

    // Painted for here rather than left to the browser's scroll event, which can come many frames later.
    private void scrollTo(final Element scroller, final int left, final int top) {
        scroller.setScrollLeft(left);
        scroller.setScrollTop(top);
        repaint();
    }

    private native void onScroll(Element scroller) /*-{
        var self = this;
        scroller.addEventListener('scroll', $entry(function () {
            self.@stroom.pathways.client.presenter.PathwayViewport::repaint()();
        }));
    }-*/;

    // What scrolls is the drawing's own outer element, which the renderer puts first in the panel.
    private Element scroller() {
        return panel.getElement().getFirstChildElement();
    }

    private Element spacer() {
        final Element scroller = scroller();
        return scroller == null
                ? null
                : scroller.getFirstChildElement();
    }
}
