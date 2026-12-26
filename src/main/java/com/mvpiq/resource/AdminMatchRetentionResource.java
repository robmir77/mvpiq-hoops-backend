package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.MatchSeasonRetentionService;
import io.quarkus.security.Authenticated;
import jakarta.enterprise.context.RequestScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.OffsetDateTime;
import java.util.UUID;

@Path("/api/admin/data-retention/matches")
@RequestScoped
@Authenticated
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class AdminMatchRetentionResource {
    @Inject RoleBasedSecurityService security;
    @Inject MatchSeasonRetentionService retention;

    public record SeasonEndRequest(OffsetDateTime seasonEndAt) {}

    @PUT
    @Path("/{matchId}/season-end")
    public Response setSeasonEnd(@PathParam("matchId") UUID matchId, SeasonEndRequest request) {
        if (!security.hasAssignedRole(UserRole.ADMIN)) {
            throw new ForbiddenException("An active administrator is required.");
        }
        if (request == null) throw new BadRequestException("Season end timestamp is required.");
        retention.setSeasonEnd(matchId, security.getCurrentUserId(), request.seasonEndAt());
        return Response.noContent().build();
    }
}
