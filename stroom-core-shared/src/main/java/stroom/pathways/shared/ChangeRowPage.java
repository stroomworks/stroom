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

package stroom.pathways.shared;

import stroom.util.shared.PageResponse;
import stroom.util.shared.ResultPage;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;
import java.util.Objects;

/**
 * One page of the rows of a Changes list, counted over the whole list as laid out.
 */
@JsonInclude(Include.NON_NULL)
public class ChangeRowPage extends ResultPage<ChangeRow> {

    /** The highest change number listed: the limit asked for, else the highest change read. */
    @JsonProperty
    private final long upTo;

    @JsonCreator
    public ChangeRowPage(@JsonProperty("values") final List<ChangeRow> values,
                         @JsonProperty("pageResponse") final PageResponse pageResponse,
                         @JsonProperty("upTo") final Long upTo) {
        super(values, pageResponse);
        this.upTo = Objects.requireNonNullElse(upTo, 0L);
    }

    public long getUpTo() {
        return upTo;
    }
}
