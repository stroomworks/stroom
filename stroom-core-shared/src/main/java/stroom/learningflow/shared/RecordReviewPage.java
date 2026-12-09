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

import java.util.List;
import java.util.Objects;

/// A page of a stream's records, each with what a translation made of it, together with the translations and
/// streams that may be chosen instead.
///
/// Only the start of a long stream is shown, as much as is read into memory before anything is decided about
/// it, which is also what the checks are run over again when a person asks what they found.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RecordReviewPage {

    @JsonProperty
    private final List<ReviewTranslation> translations;
    @JsonProperty
    private final String bindingUuid;
    @JsonProperty
    private final List<ReviewStream> streams;
    @JsonProperty
    private final Long streamId;
    @JsonProperty
    private final List<ReviewedRecord> records;
    @JsonProperty
    private final int offset;
    @JsonProperty
    private final int shown;
    @JsonProperty
    private final int total;
    @JsonProperty
    private final boolean complete;
    @JsonProperty
    private final String refusal;

    /// @param translations The learner's translations that may be reviewed: its draft and its translation in
    ///                     use, those it has.
    /// @param bindingUuid  The translation these records are of.
    /// @param streams      The streams it may be reviewed over.
    /// @param streamId     The stream these records are from.
    /// @param records      The page of records, in stream order.
    /// @param offset       How many records the filter admits before this page.
    /// @param shown        How many records the filter admits in all.
    /// @param total        How many records were read, whatever the filter.
    /// @param complete     Whether the records read are the whole stream, rather than its start.
    /// @param refusal      Why no records can be shown, where they can't; otherwise null.
    @JsonCreator
    public RecordReviewPage(@JsonProperty("translations") final List<ReviewTranslation> translations,
                            @JsonProperty("bindingUuid") final String bindingUuid,
                            @JsonProperty("streams") final List<ReviewStream> streams,
                            @JsonProperty("streamId") final Long streamId,
                            @JsonProperty("records") final List<ReviewedRecord> records,
                            @JsonProperty("offset") final Integer offset,
                            @JsonProperty("shown") final Integer shown,
                            @JsonProperty("total") final Integer total,
                            @JsonProperty("complete") final Boolean complete,
                            @JsonProperty("refusal") final String refusal) {
        this.translations = translations == null
                ? List.of()
                : List.copyOf(translations);
        this.bindingUuid = bindingUuid;
        this.streams = streams == null
                ? List.of()
                : List.copyOf(streams);
        this.streamId = streamId;
        this.records = records == null
                ? List.of()
                : List.copyOf(records);
        this.offset = Objects.requireNonNullElse(offset, 0);
        this.shown = Objects.requireNonNullElse(shown, 0);
        this.total = Objects.requireNonNullElse(total, 0);
        this.complete = Objects.requireNonNullElse(complete, true);
        this.refusal = refusal;
    }

    /// A page that shows nothing, and says why.
    ///
    /// @param translations The translations that may be chosen, which may be none.
    /// @param bindingUuid  The translation asked about, if one was settled.
    /// @param streams      The streams that may be chosen, which may be none.
    /// @param streamId     The stream asked about, if one was settled.
    /// @param refusal      Why no records can be shown.
    /// @return The page.
    public static RecordReviewPage refused(final List<ReviewTranslation> translations,
                                           final String bindingUuid,
                                           final List<ReviewStream> streams,
                                           final Long streamId,
                                           final String refusal) {
        return new RecordReviewPage(translations, bindingUuid, streams, streamId, List.of(), 0, 0, 0, true,
                refusal);
    }

    /// @return The learner's translations that may be reviewed.
    public List<ReviewTranslation> getTranslations() {
        return translations;
    }

    /// @return The translation these records are of; null where there is none.
    public String getBindingUuid() {
        return bindingUuid;
    }

    /// @return The streams the translation may be reviewed over.
    public List<ReviewStream> getStreams() {
        return streams;
    }

    /// @return The stream these records are from; null where there is none.
    public Long getStreamId() {
        return streamId;
    }

    /// @return The page of records, in stream order.
    public List<ReviewedRecord> getRecords() {
        return records;
    }

    /// @return How many records the filter admits before this page.
    public int getOffset() {
        return offset;
    }

    /// @return How many records the filter admits in all.
    public int getShown() {
        return shown;
    }

    /// @return How many records were read, whatever the filter.
    public int getTotal() {
        return total;
    }

    /// @return Whether the records read are the whole stream, rather than its start.
    public boolean isComplete() {
        return complete;
    }

    /// @return Why no records can be shown, where they can't; otherwise null.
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
        final RecordReviewPage that = (RecordReviewPage) o;
        return offset == that.offset
               && shown == that.shown
               && total == that.total
               && complete == that.complete
               && Objects.equals(translations, that.translations)
               && Objects.equals(bindingUuid, that.bindingUuid)
               && Objects.equals(streams, that.streams)
               && Objects.equals(streamId, that.streamId)
               && Objects.equals(records, that.records)
               && Objects.equals(refusal, that.refusal);
    }

    @Override
    public int hashCode() {
        return Objects.hash(translations, bindingUuid, streams, streamId, records, offset, shown, total, complete,
                refusal);
    }

    @Override
    public String toString() {
        return "RecordReviewPage{" + bindingUuid + ", stream=" + streamId + ", " + records.size() + " of " + shown
               + " shown of " + total + ", complete=" + complete + ", refusal=" + refusal + '}';
    }
}
