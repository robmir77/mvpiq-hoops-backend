package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.Organization;
import com.mvpiq.model.OrganizationMembership;
import com.mvpiq.model.Team;
import com.mvpiq.model.TeamMatch;
import com.mvpiq.model.User;
import com.mvpiq.repositories.OrganizationMembershipRepository;
import com.mvpiq.repositories.TeamMatchRepository;
import com.mvpiq.repositories.TeamMembershipRepository;
import com.mvpiq.repositories.TeamRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.*;

@Path("/api")
@Authenticated
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class TeamMatchResource {
    private static final Set<String> STATUSES = Set.of("SCHEDULED", "CONFIRMED", "POSTPONED", "CANCELLED");
    private static final Set<String> HOME_AWAY = Set.of("HOME", "AWAY", "NEUTRAL");

    @Inject TeamRepository teams;
    @Inject TeamMatchRepository matches;
    @Inject TeamMembershipRepository teamMemberships;
    @Inject OrganizationMembershipRepository organizationMemberships;
    @Inject UserRepository users;
    @Inject RoleBasedSecurityService security;

    @GET
    @Path("/teams/{teamId}/matches")
    @Transactional
    public Response list(@PathParam("teamId") UUID teamId,
                         @QueryParam("from") String from,
                         @QueryParam("to") String to) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireTeamAccess(team, actorId);
        OffsetDateTime fromDate = parseOptionalDate(from, "from");
        OffsetDateTime toDate = parseOptionalDate(to, "to");
        if (fromDate != null && toDate != null && toDate.isBefore(fromDate)) {
            throw new BadRequestException("to must be on or after from");
        }
        List<Map<String, Object>> result = matches.find(
                "team.id = ?1 and deletedAt is null order by startsAt asc", teamId).list().stream()
                .filter(match -> fromDate == null || !match.getStartsAt().isBefore(fromDate))
                .filter(match -> toDate == null || !match.getStartsAt().isAfter(toDate))
                .map(this::view).toList();
        return Response.ok(result).build();
    }

    @POST
    @Path("/teams/{teamId}/matches")
    @Transactional
    public Response create(@PathParam("teamId") UUID teamId, Map<String, Object> body) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireOrganizationManager(team.getOrganization(), actorId);
        User actor = users.findById(actorId);
        if (actor == null) throw new NotAuthorizedException("Authenticated user not found");

        TeamMatch match = new TeamMatch();
        match.setTeam(team);
        match.setCreatedBy(actor);
        apply(match, body, true);
        matches.persist(match);
        return Response.status(Response.Status.CREATED).entity(view(match)).build();
    }

    @PUT
    @Path("/teams/{teamId}/matches/{matchId}")
    @Transactional
    public Response update(@PathParam("teamId") UUID teamId,
                           @PathParam("matchId") UUID matchId,
                           Map<String, Object> body) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireOrganizationManager(team.getOrganization(), actorId);
        TeamMatch match = findMatch(teamId, matchId);
        apply(match, body, false);
        return Response.ok(view(match)).build();
    }

    @DELETE
    @Path("/teams/{teamId}/matches/{matchId}")
    @Transactional
    public Response cancel(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireOrganizationManager(team.getOrganization(), actorId);
        TeamMatch match = findMatch(teamId, matchId);
        match.setStatus("CANCELLED");
        return Response.ok(view(match)).build();
    }

    private void apply(TeamMatch match, Map<String, Object> body, boolean creating) {
        String opponent = text(body, "opponentName");
        if (opponent != null) {
            if (opponent.length() > 120) throw new BadRequestException("opponentName must be at most 120 characters");
            match.setOpponentName(opponent);
        } else if (creating) {
            throw new BadRequestException("opponentName is required");
        }

        OffsetDateTime startsAt = parseOptionalDate(text(body, "startsAt"), "startsAt");
        if (startsAt != null) match.setStartsAt(startsAt);
        else if (creating) throw new BadRequestException("startsAt is required");

        if (body != null && body.containsKey("endsAt")) {
            OffsetDateTime endsAt = parseOptionalDate(text(body, "endsAt"), "endsAt");
            match.setEndsAt(endsAt);
        }
        if (match.getStartsAt() != null && match.getEndsAt() != null
                && !match.getEndsAt().isAfter(match.getStartsAt())) {
            throw new BadRequestException("endsAt must be after startsAt");
        }

        if (body != null && body.containsKey("venueName")) match.setVenueName(text(body, "venueName"));
        if (body != null && body.containsKey("competitionName")) match.setCompetitionName(text(body, "competitionName"));
        if (body != null && body.containsKey("notes")) match.setNotes(text(body, "notes"));

        String homeAway = text(body, "homeAway");
        if (homeAway != null) {
            homeAway = homeAway.toUpperCase(Locale.ROOT);
            if (!HOME_AWAY.contains(homeAway)) throw new BadRequestException("homeAway must be HOME, AWAY or NEUTRAL");
            match.setHomeAway(homeAway);
        } else if (creating) match.setHomeAway("HOME");

        String status = text(body, "status");
        if (status != null) {
            status = status.toUpperCase(Locale.ROOT);
            if (!STATUSES.contains(status)) throw new BadRequestException("Invalid match status");
            match.setStatus(status);
        } else if (creating) match.setStatus("SCHEDULED");
    }

    private Team requireTeam(UUID teamId) {
        Team team = teams.findById(teamId);
        if (team == null || !"ACTIVE".equals(team.getStatus()) || team.getOrganization() == null
                || !"ACTIVE".equals(team.getOrganization().getStatus())) {
            throw new NotFoundException("Team not found");
        }
        return team;
    }

    private TeamMatch findMatch(UUID teamId, UUID matchId) {
        TeamMatch match = matches.find("id = ?1 and team.id = ?2 and deletedAt is null", matchId, teamId).firstResult();
        if (match == null) throw new NotFoundException("Team match not found");
        return match;
    }

    private UUID requireUser() {
        UUID id = security.getCurrentUserId();
        if (id == null) throw new NotAuthorizedException("Authentication required");
        return id;
    }

    private void requireOrganizationManager(Organization organization, UUID userId) {
        if (security.hasRole(UserRole.ADMIN)) return;
        OrganizationMembership membership = organizationMemberships.find(
                "organization.id = ?1 and user.id = ?2 and status = 'ACTIVE'",
                organization.getId(), userId).firstResult();
        if (membership == null || !isCurrent(membership.getStartsAt(), membership.getEndsAt())
                || !Set.of("OWNER", "ADMIN").contains(membership.getMembershipRole())) {
            throw new ForbiddenException("Organization owner or administrator required");
        }
    }

    private void requireTeamAccess(Team team, UUID userId) {
        if (security.hasRole(UserRole.ADMIN)) return;
        var membership = teamMemberships.find(
                "team.id = ?1 and user.id = ?2 and status = 'ACTIVE'",
                team.getId(), userId).firstResult();
        if (membership != null && isCurrent(membership.getStartsAt(), membership.getEndsAt())) return;
        requireOrganizationMember(team.getOrganization(), userId);
    }

    private void requireOrganizationMember(Organization organization, UUID userId) {
        if (security.hasRole(UserRole.ADMIN)) return;
        OrganizationMembership membership = organizationMemberships.find(
                "organization.id = ?1 and user.id = ?2 and status = 'ACTIVE'",
                organization.getId(), userId).firstResult();
        if (membership == null || !isCurrent(membership.getStartsAt(), membership.getEndsAt())) {
            throw new ForbiddenException("Active organization membership required");
        }
    }

    private boolean isCurrent(OffsetDateTime startsAt, OffsetDateTime endsAt) {
        OffsetDateTime now = OffsetDateTime.now();
        return (startsAt == null || !startsAt.isAfter(now)) && (endsAt == null || !endsAt.isBefore(now));
    }

    private String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String value = body.get(key).toString().trim();
        return value.isEmpty() ? null : value;
    }

    private OffsetDateTime parseOptionalDate(String value, String field) {
        if (value == null) return null;
        try { return OffsetDateTime.parse(value); }
        catch (DateTimeParseException ex) { throw new BadRequestException(field + " must be an ISO-8601 timestamp with timezone"); }
    }

    private Map<String, Object> view(TeamMatch match) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", match.getId());
        result.put("teamId", match.getTeam().getId());
        result.put("opponentName", match.getOpponentName());
        result.put("startsAt", match.getStartsAt());
        result.put("endsAt", match.getEndsAt());
        result.put("venueName", match.getVenueName());
        result.put("competitionName", match.getCompetitionName());
        result.put("homeAway", match.getHomeAway());
        result.put("status", match.getStatus());
        result.put("notes", match.getNotes());
        result.put("createdAt", match.getCreatedAt());
        result.put("updatedAt", match.getUpdatedAt());
        return result;
    }
}
