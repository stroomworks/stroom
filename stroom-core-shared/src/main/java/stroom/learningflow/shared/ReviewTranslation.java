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

/// A translation of one learner that a person may review record by record: its draft awaiting review, or the
/// translation in use.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ReviewTranslation {

    @JsonProperty
    private final String bindingUuid;
    @JsonProperty
    private final boolean draft;
    @JsonProperty
    private final Long attemptId;

    /// @param bindingUuid The translation's binding.
    /// @param draft       Whether it is a draft awaiting review; otherwise it is in use.
    /// @param attemptId   The session that learned it, where that is known.
    @JsonCreator
    public ReviewTranslation(@JsonProperty("bindingUuid") final String bindingUuid,
                             @JsonProperty("draft") final Boolean draft,
                             @JsonProperty("attemptId") final Long attemptId) {
        this.bindingUuid = bindingUuid;
        this.draft = Objects.requireNonNullElse(draft, false);
        this.attemptId = attemptId;
    }

    /// @return The translation's binding.
    public String getBindingUuid() {
        return bindingUuid;
    }

    /// @return Whether it is a draft awaiting review; otherwise it is in use.
    public boolean isDraft() {
        return draft;
    }

    /// @return The session that learned it, where that is known; otherwise null.
    public Long getAttemptId() {
        return attemptId;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final ReviewTranslation that = (ReviewTranslation) o;
        return draft == that.draft
               && Objects.equals(bindingUuid, that.bindingUuid)
               && Objects.equals(attemptId, that.attemptId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(bindingUuid, draft, attemptId);
    }

    @Override
    public String toString() {
        return "ReviewTranslation{" + bindingUuid + ", draft=" + draft + ", attempt=" + attemptId + '}';
    }
}
