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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/// One row of a learned mapping's table: a code the sample showed, and what the event says for it. Its key
/// is [MappingKeys#row].
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingRowView {

    @JsonProperty
    private final String code;
    @JsonProperty
    private final String meaning;

    /// @param code    The code, as the record holds it. It may be empty, and may hold any character.
    /// @param meaning What the table gives for the code.
    @JsonCreator
    public MappingRowView(@JsonProperty("code") final String code,
                          @JsonProperty("meaning") final String meaning) {
        this.code = code;
        this.meaning = meaning;
    }

    /// @return The code, as the record holds it.
    public String getCode() {
        return code;
    }

    /// @return What the table gives for the code.
    public String getMeaning() {
        return meaning;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingRowView that = (MappingRowView) o;
        return Objects.equals(code, that.code)
               && Objects.equals(meaning, that.meaning);
    }

    @Override
    public int hashCode() {
        return Objects.hash(code, meaning);
    }

    @Override
    public String toString() {
        return "\"" + code + "\" → \"" + meaning + "\"";
    }
}
