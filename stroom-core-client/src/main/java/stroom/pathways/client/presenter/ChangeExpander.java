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

import stroom.svg.shared.SvgImage;
import stroom.util.shared.Expander;

/**
 * An {@link Expander} that carries the symbol a leaf row should show instead of the plain bullet, so the
 * changes list can mark a row by what kind of change it is. Only {@link ChangeExpanderCell} reads the
 * icon; everything else treats this as an ordinary expander, so a trace row's arrows are unaffected.
 */
class ChangeExpander extends Expander {

    private final SvgImage leafIcon;

    ChangeExpander(final int depth, final boolean expanded, final boolean leaf, final SvgImage leafIcon) {
        super(depth, expanded, leaf);
        this.leafIcon = leafIcon;
    }

    SvgImage getLeafIcon() {
        return leafIcon;
    }
}
