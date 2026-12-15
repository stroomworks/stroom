/*
 * Copyright 2025 Crown Copyright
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

import stroom.pathways.shared.pathway.Constraint;
import stroom.util.shared.FetchWithUuid;
import stroom.util.shared.ResourcePaths;
import stroom.util.shared.RestResource;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.fusesource.restygwt.client.DirectRestService;

import java.util.Map;


@Tag(name = "Pathways")
@Path(PathwaysResource.BASE_PATH)
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public interface PathwaysResource extends RestResource, DirectRestService, FetchWithUuid<PathwaysDoc> {

    String BASE_PATH = "/pathways" + ResourcePaths.V2;
    String FIND_PATHWAYS_SUB_PATH = "/findPathways";
    String FETCH_PATHWAY_SUB_PATH = "/fetchPathway";
    String FETCH_CONSTRAINTS_SUB_PATH = "/fetchConstraints";
    String FIND_CHANGE_SETS_SUB_PATH = "/findChangeSets";
    String FIND_CHANGE_ROWS_SUB_PATH = "/findChangeRows";
    String FIND_VIOLATIONS_SUB_PATH = "/findViolations";

    @GET
    @Path("/{uuid}")
    @Operation(
            summary = "Fetch pathways doc by its UUID",
            operationId = "fetchPathways")
    PathwaysDoc fetch(@PathParam("uuid") String uuid);

    @PUT
    @Path("/{uuid}")
    @Operation(
            summary = "Update an pathways doc",
            operationId = "updatePathways")
    PathwaysDoc update(@PathParam("uuid") String uuid,
                       @Parameter(description = "doc", required = true) PathwaysDoc doc);

    @POST
    @Path(FIND_PATHWAYS_SUB_PATH)
    @Operation(
            summary = "Find pathways",
            operationId = "findPathways")
    PathwayResultPage findPathways(
            @Parameter(description = "criteria", required = true) FindPathwayCriteria criteria);

    @POST
    @Path(FETCH_PATHWAY_SUB_PATH)
    @Operation(
            summary = "Fetch one learnt pathway as it stood at a moment, with what a drawing needs",
            operationId = "fetchPathway")
    PathwayAsAt fetchPathway(
            @Parameter(description = "request", required = true) FetchPathwayRequest request);

    @POST
    @Path(FETCH_CONSTRAINTS_SUB_PATH)
    @Operation(
            summary = "Fetch the constraints of one node of a learnt pathway as it stood at a moment",
            operationId = "fetchPathwayConstraints")
    Map<String, Constraint> fetchConstraints(
            @Parameter(description = "request", required = true) FetchConstraintsRequest request);

    @POST
    @Path(FIND_CHANGE_SETS_SUB_PATH)
    @Operation(
            summary = "Find the entries of one learnt pathway's Changes list around a centre entry",
            operationId = "findPathwayChangeSets")
    ChangeSetPage findChangeSets(
            @Parameter(description = "request", required = true) FindChangeSetsRequest request);

    @POST
    @Path(FIND_CHANGE_ROWS_SUB_PATH)
    @Operation(
            summary = "Find one page of the rows of one learnt pathway's Changes list",
            operationId = "findPathwayChangeRows")
    ChangeRowPage findChangeRows(
            @Parameter(description = "request", required = true) FindChangeRowsRequest request);

    @POST
    @Path(FIND_VIOLATIONS_SUB_PATH)
    @Operation(
            summary = "Find the changes a lock refused on one learnt pathway",
            operationId = "findPathwayViolations")
    PathwayViolationResultPage findViolations(
            @Parameter(description = "criteria", required = true) FindPathwayViolationCriteria criteria);

    @DELETE
    @Path("/deletePathway")
    @Operation(
            summary = "Delete pathway",
            operationId = "deletePathway")
    Boolean deletePathway(
            @Parameter(description = "change", required = true) DeletePathway deletePathway);

    @POST
    @Path("/removeNode")
    @Operation(
            summary = "Remove a node and everything under it from a learnt pathway",
            operationId = "removePathwayNode")
    Boolean removeNode(
            @Parameter(description = "change", required = true) RemoveNode removeNode);

    @POST
    @Path("/removeConstraints")
    @Operation(
            summary = "Remove constraints from a node of a learnt pathway",
            operationId = "removePathwayConstraints")
    Boolean removeConstraints(
            @Parameter(description = "change", required = true) RemoveConstraints removeConstraints);

    @POST
    @Path("/editConstraint")
    @Operation(
            summary = "Add a constraint to a node of a learnt pathway, or change one it has",
            operationId = "editPathwayConstraint")
    Boolean editConstraint(
            @Parameter(description = "change", required = true) EditConstraint editConstraint);

    @POST
    @Path("/editLocks")
    @Operation(
            summary = "Set the locks of a learnt pathway, one of its nodes or one of a node's constraints",
            operationId = "editPathwayLocks")
    Boolean editLocks(
            @Parameter(description = "change", required = true) EditLocks editLocks);

    @POST
    @Path("/rollbackNode")
    @Operation(
            summary = "Put a node of a learnt pathway back as it stood after the given change, restoring "
                      + "any deleted nodes above it and replacing a newer node of the same name",
            operationId = "rollbackPathwayNode")
    Boolean rollbackNode(
            @Parameter(description = "change", required = true) RollbackNode rollbackNode);
}
