/*
 * Copyright 2016 Crown Copyright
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

package stroom.widget.util.client;

import com.google.gwt.event.shared.EventBus;
import com.google.gwt.event.shared.GwtEvent;
import com.google.gwt.event.shared.HandlerRegistration;
import com.google.gwt.event.shared.HasHandlers;
import com.google.gwt.event.shared.SimpleEventBus;
import com.google.gwt.user.client.Timer;

public class DoubleSelectTester implements HasHandlers {

    private static final int DOUBLE_SELECT_DELAY = DoubleClickTester.DOUBLE_CLICK_PERIOD;

    private final Timer doubleSelectTimer;
    private Object lastSelection;
    private double lastTime;
    private boolean inDoubleSelectPeriod;

    private EventBus eventBus;

    public DoubleSelectTester() {
        // Create timer to deal with double clicks.
        doubleSelectTimer = new Timer() {
            @Override
            public void run() {
                clear();
            }
        };
    }

    /**
     * Test that the same object was clicked twice.
     */
    public boolean test(final Object selection) {
        if (inDoubleSelectPeriod && isLast(selection)) {
            return onDouble();

        } else {
            remember(selection);
            doubleSelectTimer.cancel();
            doubleSelectTimer.schedule(DOUBLE_SELECT_DELAY);
            return false;
        }
    }

    /**
     * Test that the same object was clicked twice within the double select period, judged by
     * when each click happened rather than when it is handled.
     *
     * @param selection The object that was clicked.
     * @param time      The time of the click in milliseconds, e.g. the browser event's time stamp.
     * @return True if this click completes a double select.
     */
    public boolean test(final Object selection, final double time) {
        if (inDoubleSelectPeriod && isLast(selection) && time - lastTime < DOUBLE_SELECT_DELAY) {
            return onDouble();

        } else {
            remember(selection);
            lastTime = time;
            return false;
        }
    }

    /**
     * Just test for a double click.
     */
    public boolean test() {
        if (inDoubleSelectPeriod) {
            clear();
            return true;

        } else {
            inDoubleSelectPeriod = true;
            doubleSelectTimer.cancel();
            doubleSelectTimer.schedule(DOUBLE_SELECT_DELAY);
            return false;
        }
    }

    private boolean isLast(final Object selection) {
        return (selection == null && lastSelection == null)
                || (selection != null && selection.equals(lastSelection));
    }

    private void remember(final Object selection) {
        lastSelection = selection;
        inDoubleSelectPeriod = true;
    }

    private boolean onDouble() {
        clear();
        DoubleSelectEvent.fire(this);
        return true;
    }

    private void clear() {
        lastSelection = null;
        lastTime = 0;
        inDoubleSelectPeriod = false;
    }

    public HandlerRegistration addDoubleSelectHandler(final DoubleSelectEvent.Handler handler) {
        if (eventBus == null) {
            eventBus = new SimpleEventBus();
        }

        return eventBus.addHandler(DoubleSelectEvent.getType(), handler);
    }

    @Override
    public void fireEvent(final GwtEvent<?> event) {
        if (eventBus != null) {
            eventBus.fireEvent(event);
        }
    }
}
