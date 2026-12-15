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

package stroom.learningflow.client.component;

/// What a check's path must lead to, which decides what the path picker ([SchemaPathPickerController]) lets
/// a path end at.
public enum SchemaPathKind {
    /// Any element or attribute that holds text, e.g. a required field.
    TEXT,
    /// An element or attribute whose text is a date and time, e.g. the time the time check judges.
    DATE_TIME,
    /// Any element or attribute at all, e.g. the branch a business rule applies to, which may hold no text.
    ANY
}
