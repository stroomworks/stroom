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
import stroom.widget.popup.client.event.HidePopupRequestEvent;
import stroom.widget.popup.client.event.ShowPopupEvent;
import stroom.widget.popup.client.presenter.PopupSize;
import stroom.widget.popup.client.presenter.PopupType;

import com.google.inject.Inject;
import com.google.web.bindery.event.shared.EventBus;
import com.gwtplatform.mvp.client.MyPresenterWidget;
import com.gwtplatform.mvp.client.View;

/**
 * Toggles the locks on one point in the document &rarr; pathway &rarr; node &rarr; constraint chain.
 *
 * <p>The same dialog serves every level. A constraint has only one lock that means anything —
 * {@link PathwayLocks#isAllowConstraintMutation()} — so for a constraint the two discovery toggles are
 * hidden and left at their default of allowed.
 */
public class PathwayLockEditPresenter extends MyPresenterWidget<PathwayLockEditPresenter.PathwayLockEditView> {

    @Inject
    public PathwayLockEditPresenter(final EventBus eventBus, final PathwayLockEditView view) {
        super(eventBus, view);
    }

    /**
     * @param locks          the locks as they stand, or null where none are set (all allowed).
     * @param constraintOnly true for a constraint, where only the mutation lock applies.
     */
    public void read(final PathwayLocks locks, final boolean constraintOnly) {
        final PathwayLocks current = locks == null
                ? PathwayLocks.builder().build()
                : locks;
        getView().setConstraintOnly(constraintOnly);
        // The checkbox reads as "lock", so it is ticked where the property is not allowed. The stored
        // lock is still kept the other way up, as an "allow".
        getView().setLockNodeDiscovery(!current.isAllowNodeDiscovery());
        getView().setLockConstraintDiscovery(!current.isAllowConstraintDiscovery());
        getView().setLockConstraintMutation(!current.isAllowConstraintMutation());
    }

    public PathwayLocks write(final boolean constraintOnly) {
        final PathwayLocks.Builder builder = PathwayLocks.builder()
                .allowConstraintMutation(!getView().isLockConstraintMutation());
        if (!constraintOnly) {
            builder.allowNodeDiscovery(!getView().isLockNodeDiscovery())
                    .allowConstraintDiscovery(!getView().isLockConstraintDiscovery());
        }
        // In constraint-only mode the hidden discovery toggles are left at the builder's default of
        // allowed, which is what they mean for a constraint.
        return builder.build();
    }

    public void show(final String caption, final HidePopupRequestEvent.Handler handler) {
        ShowPopupEvent.builder(this)
                .popupType(PopupType.OK_CANCEL_DIALOG)
                .popupSize(PopupSize.resizable(300, 350))
                .caption(caption)
                .onHideRequest(handler)
                .fire();
    }

    public interface PathwayLockEditView extends View {

        void setConstraintOnly(boolean constraintOnly);

        boolean isLockNodeDiscovery();

        void setLockNodeDiscovery(boolean lockNodeDiscovery);

        boolean isLockConstraintDiscovery();

        void setLockConstraintDiscovery(boolean lockConstraintDiscovery);

        boolean isLockConstraintMutation();

        void setLockConstraintMutation(boolean lockConstraintMutation);
    }
}
