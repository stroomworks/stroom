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

package stroom.learningflow.shared;

import stroom.learningflow.shared.MappingKeys.Key;
import stroom.learningflow.shared.MappingKeys.Part;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestMappingKeys {

    @Test
    void eachPartHasItsOwnPrefix() {
        assertThat(MappingKeys.field("data[@name='user']/@value")).isEqualTo("field:data[@name='user']/@value");
        assertThat(MappingKeys.value("user")).isEqualTo("value:user");
        assertThat(MappingKeys.table("authAction")).isEqualTo("table:authAction");
        assertThat(MappingKeys.row("authAction", "LOGON")).isEqualTo("row:authAction:LOGON");
        assertThat(MappingKeys.kind("logon")).isEqualTo("kind:logon");
        assertThat(MappingKeys.slot("logon", "EventDetail/Authenticate/Action"))
                .isEqualTo("slot:logon:EventDetail/Authenticate/Action");
        assertThat(MappingKeys.slot(null, "EventSource/User/Id")).isEqualTo("slot:*:EventSource/User/Id");
    }

    @Test
    void eachKeyReadsBackIntoItsParts() {
        assertThat(MappingKeys.parse(MappingKeys.value("user"))).isEqualTo(key(Part.VALUE, "user", null));
        assertThat(MappingKeys.parse(MappingKeys.table("granted"))).isEqualTo(key(Part.TABLE, "granted", null));
        assertThat(MappingKeys.parse(MappingKeys.kind("logoff"))).isEqualTo(key(Part.KIND, "logoff", null));
        assertThat(MappingKeys.parse(MappingKeys.TIME)).isEqualTo(key(Part.TIME, null, null));
        assertThat(MappingKeys.parse(MappingKeys.row("granted", "DENIED")))
                .isEqualTo(key(Part.ROW, "granted", "DENIED"));
        assertThat(MappingKeys.parse(MappingKeys.slot("logon", "EventSource/User/Id")))
                .isEqualTo(key(Part.SLOT, "logon", "EventSource/User/Id"));
        assertThat(MappingKeys.parse(MappingKeys.slot(null, "EventSource/User/Id")))
                .isEqualTo(key(Part.SLOT, null, "EventSource/User/Id"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "a:b", "::", "logged on", "time", "*", "value:x", "\"quoted\" & <marked>"})
    void aRowsCodeMayHoldAnything(final String code) {
        assertThat(MappingKeys.parse(MappingKeys.row("action", code))).isEqualTo(key(Part.ROW, "action", code));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "EventDetail/Authenticate/Action",
            "EventDetail/{$category}/Action",
            "EventSource/Device/@Type",
            "EventDetail/Unknown/Data[@Name='a:b']/@Value"})
    void aSlotsPathMayHoldBracesAttributesAndColons(final String path) {
        assertThat(MappingKeys.parse(MappingKeys.slot("logon", path))).isEqualTo(key(Part.SLOT, "logon", path));
        assertThat(MappingKeys.parse(MappingKeys.slot(null, path))).isEqualTo(key(Part.SLOT, null, path));
    }

    @ParameterizedTest
    @ValueSource(strings = {"data[@name='user']/@value", "map[@key='a:b']/string", "time", "", "Event/@x"})
    void aFieldsPathMayHoldAnything(final String path) {
        assertThat(MappingKeys.parse(MappingKeys.field(path))).isEqualTo(key(Part.FIELD, path, null));
    }

    @Test
    void theSharedPartOfTheEventIsNotAKind() {
        assertThat(MappingKeys.slot(null, "EventSource/User/Id"))
                .isNotEqualTo(MappingKeys.slot("shared", "EventSource/User/Id"));
        assertThatThrownBy(() -> MappingKeys.slot(MappingKeys.SHARED, "EventSource/User/Id"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aNameThatWouldMakeAKeyAmbiguousIsRefused() {
        assertThatThrownBy(() -> MappingKeys.row("a:b", "c")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MappingKeys.kind("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> MappingKeys.value(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> MappingKeys.field(null)).isInstanceOf(NullPointerException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "user", "values:user", "value:", "row:action", "row::code", "slot:path", "times"})
    void whatIsNotAKeyIsRefused(final String key) {
        assertThatThrownBy(() -> MappingKeys.parse(key)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void noKeyIsRefused() {
        assertThatThrownBy(() -> MappingKeys.parse(null)).isInstanceOf(IllegalArgumentException.class);
    }

    private static Key key(final Part part, final String name, final String detail) {
        // The key's constructor is private, so make the expected key the way the screen would read one.
        final String text = switch (part) {
            case FIELD -> MappingKeys.field(name);
            case VALUE -> MappingKeys.value(name);
            case TABLE -> MappingKeys.table(name);
            case ROW -> MappingKeys.row(name, detail);
            case TIME -> MappingKeys.TIME;
            case KIND -> MappingKeys.kind(name);
            case SLOT -> MappingKeys.slot(name, detail);
        };
        final Key key = MappingKeys.parse(text);
        assertThat(key.getPart()).isEqualTo(part);
        assertThat(key.getName()).isEqualTo(name);
        assertThat(key.getDetail()).isEqualTo(detail);
        return key;
    }
}
