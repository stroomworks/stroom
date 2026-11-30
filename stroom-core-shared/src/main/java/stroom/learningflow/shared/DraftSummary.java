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

import stroom.docref.DocRef;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Objects;

/// What a learning run's translation is made of, for a person deciding whether to approve it: the fragment
/// pipeline it wrote, the documents that pipeline uses, and whether the fragment can be stepped through on
/// its own.
///
/// A fragment for raw text starts with a parser, so stepping it over the stream it learned from shows each
/// element's output. A fragment for input that is already XML or JSON has no parser of its own (one is added
/// only while it runs), so Stroom's stepping can't read the stream through it.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class DraftSummary {

    @JsonProperty
    private final DocRef fragment;
    @JsonProperty
    private final List<DocRef> documents;
    @JsonProperty
    private final boolean steppable;

    /// @param fragment  The fragment pipeline the run wrote; null where it no longer exists.
    /// @param documents The documents the fragment uses (text converters and XSLTs), in the order its
    ///                  elements run.
    /// @param steppable Whether the fragment starts with a parser, so it can be stepped through on its own.
    @JsonCreator
    public DraftSummary(@JsonProperty("fragment") final DocRef fragment,
                        @JsonProperty("documents") final List<DocRef> documents,
                        @JsonProperty("steppable") final Boolean steppable) {
        this.fragment = fragment;
        this.documents = documents == null
                ? List.of()
                : List.copyOf(documents);
        this.steppable = Objects.requireNonNullElse(steppable, false);
    }

    /// @return A summary of a translation that no longer exists, e.g. because it was rejected.
    public static DraftSummary gone() {
        return new DraftSummary(null, List.of(), false);
    }

    /// @return The fragment pipeline the run wrote; null where it no longer exists.
    public DocRef getFragment() {
        return fragment;
    }

    /// @return The documents the fragment uses, in the order its elements run.
    public List<DocRef> getDocuments() {
        return documents;
    }

    /// @return Whether the fragment starts with a parser, so it can be stepped through on its own.
    public boolean isSteppable() {
        return steppable;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final DraftSummary that = (DraftSummary) o;
        return steppable == that.steppable
               && Objects.equals(fragment, that.fragment)
               && Objects.equals(documents, that.documents);
    }

    @Override
    public int hashCode() {
        return Objects.hash(fragment, documents, steppable);
    }

    @Override
    public String toString() {
        return "DraftSummary{" + fragment + ", " + documents + ", steppable=" + steppable + '}';
    }
}
