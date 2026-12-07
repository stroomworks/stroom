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

/// A learned mapping as the review screen shows it: what the model wrote in place of a stylesheet, with
/// every part in the order the model wrote it.
///
/// The mapping itself is never stored apart from its stylesheet; this is read from the stylesheet each time
/// it is asked for. Each part has a key ([MappingKeys]) that the screen uses to link it to the record's
/// fields and to the event it writes.
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MappingView {

    @JsonProperty
    private final InputKind inputKind;
    @JsonProperty
    private final String inputNamespace;
    @JsonProperty
    private final String record;
    @JsonProperty
    private final List<MappingValueView> values;
    @JsonProperty
    private final List<MappingTableView> tables;
    @JsonProperty
    private final MappingTimeView time;
    @JsonProperty
    private final List<MappingSlotView> event;
    @JsonProperty
    private final List<MappingKindView> kinds;
    @JsonProperty
    private final String json;
    @JsonProperty
    private final boolean editedByHand;
    @JsonProperty
    private final List<String> jsonKeys;

    /// @param inputKind      What the records are.
    /// @param inputNamespace The records' default element namespace; empty for none.
    /// @param record         The element that is one record, as an XSLT match pattern.
    /// @param values         The named values, in order.
    /// @param tables         The tables, in order.
    /// @param time           Where each record's time is; null where the mapping says nothing of it.
    /// @param event          The event, or, where there are kinds, the part of it every kind shares.
    /// @param kinds          The kinds of record, in the order they are tried; empty where there are none.
    /// @param json           The mapping as the model wrote it, for the screen's JSON view; laid out a part a
    ///                       line where the model wrote it on one line.
    /// @param editedByHand   Whether the stylesheet has been changed since it was compiled from the mapping,
    ///                       so that the mapping no longer describes what runs.
    /// @param jsonKeys       The key of the part each line of the JSON belongs to, a line at a time; empty for a
    ///                       line that belongs to none, such as the input's.
    @JsonCreator
    public MappingView(@JsonProperty("inputKind") final InputKind inputKind,
                       @JsonProperty("inputNamespace") final String inputNamespace,
                       @JsonProperty("record") final String record,
                       @JsonProperty("values") final List<MappingValueView> values,
                       @JsonProperty("tables") final List<MappingTableView> tables,
                       @JsonProperty("time") final MappingTimeView time,
                       @JsonProperty("event") final List<MappingSlotView> event,
                       @JsonProperty("kinds") final List<MappingKindView> kinds,
                       @JsonProperty("json") final String json,
                       @JsonProperty("editedByHand") final Boolean editedByHand,
                       @JsonProperty("jsonKeys") final List<String> jsonKeys) {
        this.inputKind = inputKind;
        this.inputNamespace = inputNamespace;
        this.record = record;
        this.values = listOf(values);
        this.tables = listOf(tables);
        this.time = time;
        this.event = listOf(event);
        this.kinds = listOf(kinds);
        this.json = json;
        this.editedByHand = Objects.requireNonNullElse(editedByHand, false);
        this.jsonKeys = listOf(jsonKeys);
    }

    /// @return What the records are.
    public InputKind getInputKind() {
        return inputKind;
    }

    /// @return The records' default element namespace; empty for none.
    public String getInputNamespace() {
        return inputNamespace;
    }

    /// @return The element that is one record, as an XSLT match pattern.
    public String getRecord() {
        return record;
    }

    /// @return The named values, in order.
    public List<MappingValueView> getValues() {
        return values;
    }

    /// @return The tables, in order.
    public List<MappingTableView> getTables() {
        return tables;
    }

    /// @return Where each record's time is; null where the mapping says nothing of it.
    public MappingTimeView getTime() {
        return time;
    }

    /// @return The event, or, where there are kinds, the part of it every kind shares.
    public List<MappingSlotView> getEvent() {
        return event;
    }

    /// @return The kinds of record, in the order they are tried.
    public List<MappingKindView> getKinds() {
        return kinds;
    }

    /// @return The mapping as the model wrote it.
    public String getJson() {
        return json;
    }

    /// @return Whether the stylesheet has been changed since it was compiled from the mapping.
    public boolean isEditedByHand() {
        return editedByHand;
    }

    /// @return The key of the part each line of the JSON belongs to, a line at a time; empty for a line that
    ///         belongs to none.
    public List<String> getJsonKeys() {
        return jsonKeys;
    }

    private static <T> List<T> listOf(final List<T> list) {
        return list == null
                ? List.of()
                : List.copyOf(list);
    }

    @Override
    public boolean equals(final Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        final MappingView that = (MappingView) o;
        return editedByHand == that.editedByHand
               && inputKind == that.inputKind
               && Objects.equals(inputNamespace, that.inputNamespace)
               && Objects.equals(record, that.record)
               && Objects.equals(values, that.values)
               && Objects.equals(tables, that.tables)
               && Objects.equals(time, that.time)
               && Objects.equals(event, that.event)
               && Objects.equals(kinds, that.kinds)
               && Objects.equals(json, that.json)
               && Objects.equals(jsonKeys, that.jsonKeys);
    }

    @Override
    public int hashCode() {
        return Objects.hash(inputKind, inputNamespace, record, values, tables, time, event, kinds, json,
                editedByHand, jsonKeys);
    }

    @Override
    public String toString() {
        return "MappingView{" + inputKind + ", record=" + record + ", " + values.size() + " values, "
               + tables.size() + " tables, " + kinds.size() + " kinds" + (editedByHand
                ? ", edited by hand"
                : "") + '}';
    }


    // --------------------------------------------------------------------------------


    /// The kinds of record a mapping reads.
    public enum InputKind {
        /// Data Splitter output, in `records:2`.
        RECORDS,
        /// JSON, as Stroom's JSON parser writes it in XML.
        JSON,
        /// Native XML, in its own namespace.
        XML
    }
}
