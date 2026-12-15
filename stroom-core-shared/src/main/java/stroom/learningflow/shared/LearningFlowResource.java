/*
 * Copyright 2016-2026 Crown Copyright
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

import stroom.util.shared.FetchWithUuid;
import stroom.util.shared.ResourcePaths;
import stroom.util.shared.RestResource;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import org.fusesource.restygwt.client.DirectRestService;

import java.util.List;

/// A Learning Flow document: how its pipelines' Smart Pipeline elements learn. Reading and writing it, the
/// built-in templates and example flows its Setup tab starts from, and what it says about a target schema.
@Tag(name = "Learning Flow")
@Path("/learningFlow" + ResourcePaths.V1)
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public interface LearningFlowResource
        extends RestResource, DirectRestService, FetchWithUuid<LearningFlowDoc> {

    /// @param uuid The Learning Flow's uuid.
    /// @return The Learning Flow.
    @GET
    @Path("/{uuid}")
    @Operation(
            summary = "Fetch a Learning Flow by its UUID",
            operationId = "fetchLearningFlow")
    LearningFlowDoc fetch(@PathParam("uuid") String uuid);

    /// @return The built-in text of a Learning Flow's templates, and the version they are at.
    @GET
    @Path("/templates")
    @Operation(
            summary = "The built-in text of a Learning Flow's templates and its version",
            operationId = "fetchLearningFlowTemplates")
    BuiltInTemplates fetchTemplates();

    /// Fetches the built-in example flows with their steps. They are defined as JSON on the server, since the
    /// client has neither classpath resources nor Jackson. A document the client opens carries its own steps,
    /// so the client needs these only to tell which example a document matches and to start a new one from.
    ///
    /// @return Every built-in setup, in the order [FlowExample] declares them.
    @GET
    @Path("/flowExamples")
    @Operation(
            summary = "The built-in default setups and their steps",
            operationId = "fetchLearningFlowFlowExamples")
    List<BuiltInFlow> flowExamples();

    /// Fetches what the Setup tab shows about a target schema: whether it is event-logging, and which elements
    /// its root may hold. The caller needs USE permission on the schema, as for the Setup tab's schema picker.
    ///
    /// @param uuid The `XMLSchema` document's UUID.
    /// @return Its summary, or null where it can't be read.
    @GET
    @Path("/targetSchema/{uuid}")
    @Operation(
            summary = "What a Learning Flow's Setup tab says about a target schema",
            operationId = "fetchLearningFlowTargetSchema")
    TargetSchemaSummary targetSchema(@PathParam("uuid") String uuid);

    /// Fetches what a target schema allows at one path within a record, so that a check's path can be chosen
    /// from the schema a level at a time rather than typed. The caller needs USE permission on the schema.
    ///
    /// @param uuid The `XMLSchema` document's UUID.
    /// @param path The path's steps below the record, joined with `/`, e.g. `EventDetail/Authenticate`; empty
    ///             or null for what a record itself holds.
    /// @return What may be there, or null where the schema can't be read.
    @GET
    @Path("/targetSchema/{uuid}/children")
    @Operation(
            summary = "What a Learning Flow's target schema allows at a path within a record",
            operationId = "fetchLearningFlowTargetSchemaChildren")
    TargetSchemaLevel targetSchemaChildren(@PathParam("uuid") String uuid, @QueryParam("path") String path);

    /// @param uuid The Learning Flow's uuid, which must be the document's.
    /// @param doc  The Learning Flow as it should be.
    /// @return The Learning Flow as saved.
    @PUT
    @Path("/{uuid}")
    @Operation(
            summary = "Update a Learning Flow",
            operationId = "updateLearningFlow")
    LearningFlowDoc update(
            @PathParam("uuid") String uuid,
            @Parameter(description = "doc", required = true) LearningFlowDoc doc);
}
