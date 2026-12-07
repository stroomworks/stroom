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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/// A learned mapping and the stream it learned from, run through it record by record, for the review screen:
/// the mapping, what reads what, and for each record shown what each part read and what it became. Or why
/// it can't be shown.
///
/// Like a draft's findings ([DraftFindings]), it quotes the stream, so it is worked out on request and never
/// stored.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingPreview {

    @JsonProperty
    private final MappingView view;
    @JsonProperty
    private final List<MappingEdge> edges;
    @JsonProperty
    private final List<MappingPreviewRecord> records;
    @JsonProperty
    private final int total;
    @JsonProperty
    private final Map<String, Integer> uses;
    @JsonProperty
    private final String refusal;

    /// @param view    The mapping; null where it can't be shown.
    /// @param edges   What reads what, as links between [MappingKeys].
    /// @param records The records shown, in stream order, then the records suggested to show what the
    ///                translation does with values the sample didn't hold
    ///                ([MappingPreviewRecord#getSuggestion]).
    /// @param total   How many records the stream holds in all, of which only some may be shown.
    /// @param uses    How many of all the stream's records each row matched and each kind took, by
    ///                key; a row or kind no record used is left out.
    /// @param refusal Why it can't be shown; null where it can.
    @JsonCreator
    public MappingPreview(@JsonProperty("view") final MappingView view,
                          @JsonProperty("edges") final List<MappingEdge> edges,
                          @JsonProperty("records") final List<MappingPreviewRecord> records,
                          @JsonProperty("total") final Integer total,
                          @JsonProperty("uses") final Map<String, Integer> uses,
                          @JsonProperty("refusal") final String refusal) {
        this.view = view;
        this.edges = edges == null
                ? List.of()
                : List.copyOf(edges);
        this.records = records == null
                ? List.of()
                : List.copyOf(records);
        this.total = Objects.requireNonNullElse(total, 0);
        // Not Map.copyOf, which isn't used anywhere else in the code the browser runs
        this.uses = uses == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(uses));
        this.refusal = refusal;
    }

    /// @param refusal Why the preview can't be shown.
    /// @return A preview refused, for that reason.
    public static MappingPreview refused(final String refusal) {
        return new MappingPreview(null, null, null, 0, null, refusal);
    }

    /// @return The mapping; null where it can't be shown.
    public MappingView getView() {
        return view;
    }

    /// @return What reads what, as links between [MappingKeys].
    public List<MappingEdge> getEdges() {
        return edges;
    }

    /// @return The records shown, in stream order, then the records suggested to show what the translation does
    ///         with values the sample didn't hold.
    public List<MappingPreviewRecord> getRecords() {
        return records;
    }

    /// @return How many records the stream holds in all, of which only some may be shown.
    public int getTotal() {
        return total;
    }

    /// @return How many of all the stream's records each row matched and each kind took, by
    ///         key; a row or kind no record used is left out.
    public Map<String, Integer> getUses() {
        return uses;
    }

    /// @return Why it can't be shown; null where it can.
    public String getRefusal() {
        return refusal;
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingPreview that = (MappingPreview) o;
        return Objects.equals(view, that.view)
               && Objects.equals(edges, that.edges)
               && Objects.equals(records, that.records)
               && total == that.total
               && Objects.equals(uses, that.uses)
               && Objects.equals(refusal, that.refusal);
    }

    @Override
    public int hashCode() {
        return Objects.hash(view, edges, records, total, uses, refusal);
    }

    @Override
    public String toString() {
        return refusal == null
                ? "MappingPreview{" + records.size() + " of " + total + " records}"
                : "MappingPreview{refused: " + refusal + '}';
    }
}
