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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonInclude.Include;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Asks for the constraints of the node at one path of a learnt pathway, as the pathway stood at the
 * moment the wrapped request names.
 */
@JsonInclude(Include.NON_NULL)
public class FetchConstraintsRequest {

    @JsonProperty
    private final FetchPathwayRequest pathwayRequest;
    @JsonProperty
    private final List<String> nodePath;

    @JsonCreator
    public FetchConstraintsRequest(@JsonProperty("pathwayRequest") final FetchPathwayRequest pathwayRequest,
                                   @JsonProperty("nodePath") final List<String> nodePath) {
        this.pathwayRequest = pathwayRequest;
        this.nodePath = nodePath;
    }

    public FetchPathwayRequest getPathwayRequest() {
        return pathwayRequest;
    }

    public List<String> getNodePath() {
        return nodePath;
    }

    @Override
    public String toString() {
        return "FetchConstraintsRequest{pathwayRequest=" + pathwayRequest + ", nodePath=" + nodePath + "}";
    }
}
