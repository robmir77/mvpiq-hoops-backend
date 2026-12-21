package com.mvpiq.resource;
import com.mvpiq.dto.*;
import com.mvpiq.service.GameMatchService;
import io.quarkus.security.Authenticated;
import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.*;
import java.util.UUID;
@Path("/api/game-matches") @Produces(MediaType.APPLICATION_JSON) @Consumes(MediaType.APPLICATION_JSON) @Authenticated
public class GameMatchResource {
 @Inject GameMatchService service;
 @POST @RolesAllowed({"PLAYER","TRAINER"}) public Response create(@QueryParam("userId") UUID userId,@Valid GameMatchRequest r){return Response.status(201).entity(GameMatchResponse.from(service.create(userId,r))).build();}
 @GET @RolesAllowed({"PLAYER","TRAINER"}) public Response list(@QueryParam("userId") UUID userId){return Response.ok(service.list(userId).stream().map(GameMatchResponse::from).toList()).build();}
 @GET @Path("/{id}") @RolesAllowed({"PLAYER","TRAINER"}) public Response get(@PathParam("id") UUID id,@QueryParam("userId") UUID userId){return Response.ok(GameMatchResponse.from(service.get(id,userId))).build();}
 @PUT @Path("/{id}") @RolesAllowed({"PLAYER","TRAINER"}) public Response update(@PathParam("id") UUID id,@QueryParam("userId") UUID userId,@Valid GameMatchUpdateRequest r){return Response.ok(GameMatchResponse.from(service.update(id,userId,r))).build();}
 @POST @Path("/{id}/clock/start") @RolesAllowed({"PLAYER","TRAINER"}) public Response start(@PathParam("id") UUID id,@QueryParam("userId") UUID userId){return Response.ok(GameMatchResponse.from(service.startClock(id,userId))).build();}
 @POST @Path("/{id}/clock/stop") @RolesAllowed({"PLAYER","TRAINER"}) public Response stop(@PathParam("id") UUID id,@QueryParam("userId") UUID userId){return Response.ok(GameMatchResponse.from(service.stopClock(id,userId))).build();}
 @DELETE @Path("/{id}") @RolesAllowed({"PLAYER","TRAINER"}) public Response delete(@PathParam("id") UUID id,@QueryParam("userId") UUID userId){service.delete(id,userId);return Response.noContent().build();}
}