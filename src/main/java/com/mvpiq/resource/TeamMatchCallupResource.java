package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.*;
import com.mvpiq.repositories.*;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.enums.NotificationType;
import com.mvpiq.service.notification.NotificationService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.time.OffsetDateTime;
import java.util.*;

@Path("/api/teams/{teamId}/matches/{matchId}/callup")
@Authenticated
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class TeamMatchCallupResource {
    private static final Set<String> LINEUP_ROLES = Set.of("UNASSIGNED", "STARTER", "SUBSTITUTE");
    private static final Set<String> RESPONSES = Set.of("AVAILABLE", "UNAVAILABLE");

    @Inject TeamRepository teams;
    @Inject TeamMatchRepository matches;
    @Inject TeamMembershipRepository teamMemberships;
    @Inject TeamMatchCallupRepository callups;
    @Inject TeamMatchCallupPlayerRepository players;
    @Inject TeamMatchCallupAuditRepository audits;
    @Inject OrganizationMembershipRepository organizationMemberships;
    @Inject UserRepository users;
    @Inject RoleBasedSecurityService security;
    @Inject NotificationService notificationService;

    @GET
    @Transactional
    public Response get(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireTeamMember(team, actorId);
        TeamMatch match = requireMatch(teamId, matchId);
        TeamMatchCallup callup = callups.find("teamMatch.id = ?1", matchId).firstResult();
        if (callup == null || ("DRAFT".equals(callup.getStatus()) && !isTeamManager(team, actorId))) {
            return Response.ok(emptyView(match)).build();
        }
        return Response.ok(view(callup)).build();
    }

    @POST
    @Transactional
    public Response createDraft(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId,
                                Map<String, Object> body) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireTeamManager(team, actorId);
        TeamMatch match = requireMatch(teamId, matchId);
        if ("CANCELLED".equals(match.getStatus())) throw new BadRequestException("Cannot create a call-up for a cancelled match");
        if (callups.find("teamMatch.id = ?1", matchId).firstResult() != null) {
            throw new ClientErrorException("A call-up already exists for this match", Response.Status.CONFLICT);
        }
        User actor = users.findById(actorId);
        if (actor == null) throw new NotAuthorizedException("Authenticated user not found");
        TeamMatchCallup callup = TeamMatchCallup.builder().teamMatch(match).team(team)
                .createdBy(actor).status("DRAFT").notes(text(body, "notes")).build();
        callups.persist(callup);
        audit(callup, actorId, "DRAFT_CREATED", null, "DRAFT", "{}" );
        return Response.status(Response.Status.CREATED).entity(view(callup)).build();
    }

    @PUT
    @Transactional
    public Response updateDraft(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId,
                                Map<String, Object> body) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireTeamManager(team, actorId);
        TeamMatchCallup callup = requireCallup(teamId, matchId);
        if (!"DRAFT".equals(callup.getStatus())) throw new ClientErrorException("Only a draft call-up can be edited", Response.Status.CONFLICT);

        if (body != null && body.containsKey("notes")) callup.setNotes(text(body, "notes"));
        Object rawPlayers = body == null ? null : body.get("players");
        if (!(rawPlayers instanceof List<?> selected)) throw new BadRequestException("players must be an array");

        List<TeamMatchCallupPlayer> current = players.find("callup.id = ?1", callup.getId()).list();
        Map<UUID, TeamMatchCallupPlayer> currentByMembership = new HashMap<>();
        for (TeamMatchCallupPlayer existing : current) {
            currentByMembership.put(existing.getTeamMembership().getId(), existing);
        }

        Set<UUID> requestedIds = new LinkedHashSet<>();
        List<TeamMatchCallupPlayer> additions = new ArrayList<>();
        for (Object item : selected) {
            if (!(item instanceof Map<?, ?> entry)) throw new BadRequestException("Each player must be an object");
            UUID membershipId = uuid(entry.get("membershipId"), "membershipId");
            if (!requestedIds.add(membershipId)) throw new BadRequestException("Duplicate player in call-up");
            TeamMembership membership = teamMemberships.findById(membershipId);
            if (membership == null || membership.getTeam() == null
                    || !teamId.equals(membership.getTeam().getId())
                    || !"PLAYER".equals(membership.getMembershipRole())
                    || !"ACTIVE".equals(membership.getStatus()) || !isCurrent(membership.getStartsAt(), membership.getEndsAt())) {
                throw new BadRequestException("Every selected player must be an active member of this team");
            }
            String lineupRole = entry.get("lineupRole") == null ? "UNASSIGNED" : entry.get("lineupRole").toString().toUpperCase(Locale.ROOT);
            if (!LINEUP_ROLES.contains(lineupRole)) throw new BadRequestException("lineupRole must be UNASSIGNED, STARTER or SUBSTITUTE");

            TeamMatchCallupPlayer existing = currentByMembership.get(membershipId);
            if (existing != null) {
                // Keep the existing row (and any response metadata) instead of violating
                // uq_callup_player_membership by inserting the same membership again.
                existing.setLineupRole(lineupRole);
            } else {
                additions.add(TeamMatchCallupPlayer.builder().callup(callup).teamMembership(membership)
                        .lineupRole(lineupRole).responseStatus("PENDING").build());
            }
        }

        current.stream()
                .filter(existing -> !requestedIds.contains(existing.getTeamMembership().getId()))
                .forEach(players::delete);
        additions.forEach(players::persist);
        audit(callup, actorId, "DRAFT_UPDATED", "DRAFT", "DRAFT", "{\"selectedPlayers\":" + requestedIds.size() + "}");
        return Response.ok(view(callup)).build();
    }

    @POST
    @Path("/publish")
    @Transactional
    public Response publish(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireTeamManager(team, actorId);
        TeamMatchCallup callup = requireCallup(teamId, matchId);
        if (!"DRAFT".equals(callup.getStatus())) throw new ClientErrorException("Only a draft call-up can be published", Response.Status.CONFLICT);
        if (players.count("callup.id = ?1", callup.getId()) == 0) throw new BadRequestException("Add at least one player before publishing");
        User actor = users.findById(actorId);
        callup.setStatus("PUBLISHED");
        callup.setPublishedBy(actor);
        callup.setPublishedAt(OffsetDateTime.now());
        audit(callup, actorId, "PUBLISHED", "DRAFT", "PUBLISHED", "{}");
        String matchDate = callup.getTeamMatch().getStartsAt().toString();
        for (TeamMatchCallupPlayer player : players.find("callup.id = ?1", callup.getId()).list()) {
            notificationService.createNotificationWithoutPush(
                    player.getTeamMembership().getUser().getId(),
                    "Nuova convocazione",
                    "Sei stato convocato per la partita " + callup.getTeamMatch().getOpponentName() + " (" + matchDate + ").",
                    NotificationType.TEAM_MATCH_CALLUP,
                    Map.of(
                            "type", "TEAM_MATCH_CALLUP",
                            "action", "OPEN_TEAM_MATCH_CALLUP",
                            "teamId", teamId.toString(),
                            "matchId", matchId.toString(),
                            "callupId", callup.getId().toString()
                    )
            );
        }
        return Response.ok(view(callup)).build();
    }

    @PATCH
    @Path("/response")
    @Transactional
    public Response respond(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId,
                            Map<String, Object> body) {
        UUID actorId = requireUser();
        requireTeam(teamId);
        TeamMatchCallup callup = requireCallup(teamId, matchId);
        if (!"PUBLISHED".equals(callup.getStatus())) throw new ClientErrorException("Responses are available only for published call-ups", Response.Status.CONFLICT);
        String response = text(body, "responseStatus");
        if (response == null) throw new BadRequestException("responseStatus is required");
        response = response.toUpperCase(Locale.ROOT);
        if (!RESPONSES.contains(response)) throw new BadRequestException("responseStatus must be AVAILABLE or UNAVAILABLE");
        TeamMembership membership = teamMemberships.find(
                "team.id = ?1 and user.id = ?2 and status = 'ACTIVE'", teamId, actorId).firstResult();
        if (membership == null || !"PLAYER".equals(membership.getMembershipRole())
                || !isCurrent(membership.getStartsAt(), membership.getEndsAt())) {
            throw new ForbiddenException("Active team membership required");
        }
        TeamMatchCallupPlayer player = players.find(
                "callup.id = ?1 and teamMembership.id = ?2", callup.getId(), membership.getId()).firstResult();
        if (player == null) throw new ForbiddenException("You are not included in this call-up");
        player.setResponseStatus(response);
        player.setResponseNote(text(body, "responseNote"));
        player.setRespondedAt(OffsetDateTime.now());
        audit(callup, actorId, "PLAYER_RESPONSE", null, null, "{\"membershipId\":\"" + membership.getId() + "\",\"responseStatus\":\"" + response + "\"}");
        return Response.ok(playerView(player)).build();
    }

    @POST
    @Path("/cancel")
    @Transactional
    public Response cancel(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireTeamManager(team, actorId);
        TeamMatchCallup callup = requireCallup(teamId, matchId);
        if ("CANCELLED".equals(callup.getStatus())) {
            throw new ClientErrorException("Call-up is already cancelled", Response.Status.CONFLICT);
        }
        String previousStatus = callup.getStatus();
        callup.setStatus("CANCELLED");
        audit(callup, actorId, "CANCELLED", previousStatus, "CANCELLED", "{}");
        return Response.ok(view(callup)).build();
    }

    @GET
    @Path("/history")
    @Transactional
    public Response history(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireTeamManager(team, actorId);
        TeamMatchCallup callup = requireCallup(teamId, matchId);
        List<Map<String, Object>> events = audits.find("callup.id = ?1 order by createdAt desc", callup.getId())
                .list().stream().map(event -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", event.getId());
                    item.put("eventType", event.getEventType());
                    item.put("previousStatus", event.getPreviousStatus());
                    item.put("newStatus", event.getNewStatus());
                    item.put("details", event.getDetails());
                    item.put("actorName", event.getActor() == null ? null : event.getActor().getDisplayName());
                    item.put("createdAt", event.getCreatedAt());
                    return item;
                }).toList();
        return Response.ok(events).build();
    }

    private void audit(TeamMatchCallup callup, UUID actorId, String eventType,
                       String previousStatus, String newStatus, String details) {
        User actor = users.findById(actorId);
        audits.persist(TeamMatchCallupAudit.builder().callup(callup).actor(actor)
                .eventType(eventType).previousStatus(previousStatus).newStatus(newStatus)
                .details(details).createdAt(OffsetDateTime.now()).build());
    }

    private Team requireTeam(UUID teamId) {
        Team team = teams.findById(teamId);
        if (team == null || !"ACTIVE".equals(team.getStatus()) || team.getOrganization() == null
                || !"ACTIVE".equals(team.getOrganization().getStatus())) throw new NotFoundException("Team not found");
        return team;
    }

    private TeamMatch requireMatch(UUID teamId, UUID matchId) {
        TeamMatch match = matches.find("id = ?1 and team.id = ?2 and deletedAt is null", matchId, teamId).firstResult();
        if (match == null) throw new NotFoundException("Team match not found");
        return match;
    }

    private TeamMatchCallup requireCallup(UUID teamId, UUID matchId) {
        TeamMatchCallup callup = callups.find("teamMatch.id = ?1 and team.id = ?2", matchId, teamId).firstResult();
        if (callup == null) throw new NotFoundException("Call-up not found");
        return callup;
    }

    private void requireTeamMember(Team team, UUID userId) {
        if (security.hasRole(UserRole.ADMIN)) return;
        TeamMembership teamMembership = teamMemberships.find(
                "team.id = ?1 and user.id = ?2 and status = 'ACTIVE'", team.getId(), userId).firstResult();
        if (teamMembership != null && isCurrent(teamMembership.getStartsAt(), teamMembership.getEndsAt())) return;
        OrganizationMembership organizationMembership = organizationMemberships.find(
                "organization.id = ?1 and user.id = ?2 and status = 'ACTIVE'",
                team.getOrganization().getId(), userId).firstResult();
        if (organizationMembership != null && isCurrent(organizationMembership.getStartsAt(), organizationMembership.getEndsAt())
                && Set.of("OWNER", "ADMIN").contains(organizationMembership.getMembershipRole())) return;
        throw new ForbiddenException("Active team membership required");
    }

    private void requireTeamManager(Team team, UUID userId) {
        if (!isTeamManager(team, userId)) throw new ForbiddenException("Team manager or trainer required");
    }

    private boolean isTeamManager(Team team, UUID userId) {
        if (security.hasRole(UserRole.ADMIN)) return true;
        OrganizationMembership orgMembership = organizationMemberships.find(
                "organization.id = ?1 and user.id = ?2 and status = 'ACTIVE'",
                team.getOrganization().getId(), userId).firstResult();
        if (orgMembership != null && isCurrent(orgMembership.getStartsAt(), orgMembership.getEndsAt())
                && Set.of("OWNER", "ADMIN").contains(orgMembership.getMembershipRole())) return true;
        TeamMembership teamMembership = teamMemberships.find(
                "team.id = ?1 and user.id = ?2 and status = 'ACTIVE'", team.getId(), userId).firstResult();
        return teamMembership != null && isCurrent(teamMembership.getStartsAt(), teamMembership.getEndsAt())
                && "TRAINER".equals(teamMembership.getMembershipRole());
    }

    private boolean isCurrent(OffsetDateTime startsAt, OffsetDateTime endsAt) {
        OffsetDateTime now = OffsetDateTime.now();
        return (startsAt == null || !startsAt.isAfter(now)) && (endsAt == null || !endsAt.isBefore(now));
    }

    private UUID requireUser() {
        UUID id = security.getCurrentUserId();
        if (id == null) throw new NotAuthorizedException("Authentication required");
        return id;
    }

    private UUID uuid(Object value, String field) {
        if (value == null) throw new BadRequestException(field + " is required");
        try { return UUID.fromString(value.toString()); }
        catch (IllegalArgumentException ex) { throw new BadRequestException("Invalid " + field); }
    }

    private String text(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String value = body.get(key).toString().trim();
        return value.isEmpty() ? null : value;
    }

    private Map<String, Object> emptyView(TeamMatch match) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", null);
        result.put("teamId", match.getTeam().getId());
        result.put("matchId", match.getId());
        result.put("matchOpponent", match.getOpponentName());
        result.put("status", "NOT_CREATED");
        result.put("notes", null);
        result.put("players", List.of());
        return result;
    }

    private Map<String, Object> view(TeamMatchCallup callup) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", callup.getId());
        result.put("teamId", callup.getTeam().getId());
        result.put("matchId", callup.getTeamMatch().getId());
        result.put("matchOpponent", callup.getTeamMatch().getOpponentName());
        result.put("matchStartsAt", callup.getTeamMatch().getStartsAt());
        result.put("status", callup.getStatus());
        result.put("notes", callup.getNotes());
        result.put("publishedAt", callup.getPublishedAt());
        result.put("players", players.find("callup.id = ?1 order by createdAt", callup.getId()).list()
                .stream().map(this::playerView).toList());
        return result;
    }

    private Map<String, Object> playerView(TeamMatchCallupPlayer player) {
        User user = player.getTeamMembership().getUser();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", player.getId());
        result.put("membershipId", player.getTeamMembership().getId());
        result.put("userId", user.getId());
        result.put("username", user.getUsername());
        result.put("displayName", user.getDisplayName());
        result.put("avatarUrl", Boolean.TRUE.equals(user.getPublicProfile()) ? user.getAvatarUrl() : null);
        result.put("jerseyNumber", player.getTeamMembership().getJerseyNumber());
        result.put("lineupRole", player.getLineupRole());
        result.put("responseStatus", player.getResponseStatus());
        result.put("responseNote", player.getResponseNote());
        result.put("respondedAt", player.getRespondedAt());
        return result;
    }
}
