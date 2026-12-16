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

package stroom.pathways.client.view;

import stroom.pathways.client.presenter.PathwayLockEditPresenter.PathwayLockEditView;
import stroom.widget.form.client.FormGroup;
import stroom.widget.tickbox.client.view.CustomCheckBox;

import com.google.gwt.uibinder.client.UiBinder;
import com.google.gwt.uibinder.client.UiField;
import com.google.gwt.user.client.ui.Widget;
import com.google.inject.Inject;
import com.gwtplatform.mvp.client.ViewImpl;

public class PathwayLockEditViewImpl extends ViewImpl implements PathwayLockEditView {

    private final Widget widget;

    @UiField
    FormGroup lockNodeDiscoveryGroup;
    @UiField
    CustomCheckBox lockNodeDiscovery;
    @UiField
    FormGroup lockConstraintDiscoveryGroup;
    @UiField
    CustomCheckBox lockConstraintDiscovery;
    @UiField
    CustomCheckBox lockConstraintMutation;

    @Inject
    public PathwayLockEditViewImpl(final Binder binder) {
        widget = binder.createAndBindUi(this);
    }

    @Override
    public Widget asWidget() {
        return widget;
    }

    @Override
    public void setConstraintOnly(final boolean constraintOnly) {
        // A constraint discovers nothing and holds no nodes, so only its mutation lock is shown.
        lockNodeDiscoveryGroup.setVisible(!constraintOnly);
        lockConstraintDiscoveryGroup.setVisible(!constraintOnly);
    }

    @Override
    public boolean isLockNodeDiscovery() {
        return lockNodeDiscovery.getValue();
    }

    @Override
    public void setLockNodeDiscovery(final boolean lockNodeDiscovery) {
        this.lockNodeDiscovery.setValue(lockNodeDiscovery);
    }

    @Override
    public boolean isLockConstraintDiscovery() {
        return lockConstraintDiscovery.getValue();
    }

    @Override
    public void setLockConstraintDiscovery(final boolean lockConstraintDiscovery) {
        this.lockConstraintDiscovery.setValue(lockConstraintDiscovery);
    }

    @Override
    public boolean isLockConstraintMutation() {
        return lockConstraintMutation.getValue();
    }

    @Override
    public void setLockConstraintMutation(final boolean lockConstraintMutation) {
        this.lockConstraintMutation.setValue(lockConstraintMutation);
    }

    public interface Binder extends UiBinder<Widget, PathwayLockEditViewImpl> {

    }
}
