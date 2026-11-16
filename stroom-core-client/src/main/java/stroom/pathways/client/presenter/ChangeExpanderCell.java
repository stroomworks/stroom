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

import stroom.cell.expander.client.ExpanderCell;
import stroom.util.shared.Expander;
import stroom.widget.util.client.SvgImageUtil;

import com.google.gwt.core.client.GWT;
import com.google.gwt.safecss.shared.SafeStyles;
import com.google.gwt.safecss.shared.SafeStylesUtils;
import com.google.gwt.safehtml.client.SafeHtmlTemplates;
import com.google.gwt.safehtml.shared.SafeHtml;
import com.google.gwt.safehtml.shared.SafeHtmlBuilder;

/**
 * The expander for the changes list. A leaf row that names a symbol shows it in place of the bullet the
 * base cell would draw, so a mutation reads as the kind of change it was and a violation as a refusal.
 * A trace row carries no symbol, so it keeps the base cell's expand and collapse arrows and the click
 * that works them.
 */
class ChangeExpanderCell extends ExpanderCell {

    // The base cell's own icon width, so a replaced leaf icon sits where its bullet would have and lines
    // up under the arrows above it.
    private static final int ICON_WIDTH = 20;

    private static volatile Template template;

    ChangeExpanderCell() {
        if (template == null) {
            template = GWT.create(Template.class);
        }
    }

    @Override
    public void render(final Context context, final Expander value, final SafeHtmlBuilder sb) {
        if (value instanceof ChangeExpander
            && value.isLeaf()
            && ((ChangeExpander) value).getLeafIcon() != null) {
            final int padding = value.getDepth() * ICON_WIDTH;
            final SafeStyles style = SafeStylesUtils.fromTrustedString("padding-left:" + padding + "px;");
            final SafeHtml icon =
                    SvgImageUtil.toSafeHtml(((ChangeExpander) value).getLeafIcon(), "expanderIcon");
            sb.append(template.expander("expanderCell", style, icon));
        } else {
            super.render(context, value, sb);
        }
    }

    interface Template extends SafeHtmlTemplates {

        @Template("<div class=\"{0}\" style=\"{1}\">{2}</div>")
        SafeHtml expander(String expanderClass, SafeStyles styles, SafeHtml icon);
    }
}
