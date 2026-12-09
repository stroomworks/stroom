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


package stroom.learningflow.learning;

/// A record a person marked as translated wrongly, with what the translation they reviewed made of it.
///
/// Every candidate for the chain's last element is run over the record, as the pipeline would give it, and
/// must clear the checks on it **and** write something other than what the person marked as wrong. A
/// translation that writes a valid event saying something false passes every check, which is why a person
/// had to find it; the only thing a gate can insist on is that it changes. What it should change to is what
/// the person's note says.
///
/// @param number Where the record sat in the stream the person reviewed, counting from 1, to name it by.
/// @param record The record as the parser split it: the single-record document the transform is given.
/// @param output What the reviewed translation wrote for it; null where it wrote nothing.
public record FlaggedRecord(int number, String record, String output) {

    /// Whether an output is the same as the one the person marked as wrong. Whitespace between elements is
    /// ignored, since it says nothing an event means.
    ///
    /// @param candidate What a candidate wrote for the record; null for nothing.
    /// @return Whether it is unchanged.
    public boolean unchangedBy(final String candidate) {
        return normalised(output).equals(normalised(candidate));
    }

    private static String normalised(final String xml) {
        return xml == null
                ? ""
                : xml.replaceAll(">\\s+<", "><").strip();
    }
}
