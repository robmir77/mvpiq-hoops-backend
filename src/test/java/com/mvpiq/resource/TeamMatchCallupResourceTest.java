package com.mvpiq.resource;

import com.mvpiq.enums.NotificationType;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.*;
import com.mvpiq.repositories.*;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.notification.NotificationService;
import io.quarkus.hibernate.orm.panache.PanacheQuery;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TeamMatchCallupResourceTest {

    @Test
    void publishesDraftAndNotifiesEverySelectedPlayer() {
        TeamMatchCallupResource resource = resource();
        UUID teamId = UUID.randomUUID();
        UUID matchId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID recipientId = UUID.randomUUID();
        Team team = team(teamId);
        TeamMatch match = match(matchId, team);
        User actor = user(actorId, "coach");
        User recipient = user(recipientId, "player");
        TeamMembership membership = TeamMembership.builder()
                .id(UUID.randomUUID()).team(team).user(recipient).status("ACTIVE").jerseyNumber(8).build();
        TeamMatchCallup callup = TeamMatchCallup.builder()
                .id(UUID.randomUUID()).team(team).teamMatch(match).status("DRAFT").build();
        TeamMatchCallupPlayer player = TeamMatchCallupPlayer.builder()
                .id(UUID.randomUUID()).callup(callup).teamMembership(membership)
                .lineupRole("STARTER").responseStatus("PENDING").build();

        authorizeAdmin(resource, team, actorId);
        PanacheQuery<TeamMatchCallup> callupQuery = mock(PanacheQuery.class);
        doReturn(callupQuery).when(resource.callups).find(anyString(), any(Object[].class));
        when(callupQuery.firstResult()).thenReturn(callup);
        when(resource.players.count(anyString(), any(Object[].class))).thenReturn(1L);
        PanacheQuery<TeamMatchCallupPlayer> playerQuery = mock(PanacheQuery.class);
        doReturn(playerQuery).when(resource.players).find(anyString(), any(Object[].class));
        when(playerQuery.list()).thenReturn(List.of(player));
        when(resource.users.findById(actorId)).thenReturn(actor);

        Response response = resource.publish(teamId, matchId);

        assertEquals(200, response.getStatus());
        assertEquals("PUBLISHED", callup.getStatus());
        assertEquals(actor, callup.getPublishedBy());
        assertNotNull(callup.getPublishedAt());
        Map<?, ?> view = (Map<?, ?>) response.getEntity();
        assertEquals("PUBLISHED", view.get("status"));
        assertEquals(1, ((List<?>) view.get("players")).size());
        verify(resource.notificationService).createNotificationWithoutPush(
                eq(recipientId),
                eq("Nuova convocazione"),
                contains("Falcons"),
                eq(NotificationType.TEAM_MATCH_CALLUP),
                argThat(data -> "TEAM_MATCH_CALLUP".equals(data.get("type"))
                        && matchId.toString().equals(data.get("matchId"))
                        && teamId.toString().equals(data.get("teamId")))
        );
        verify(resource.audits).persist(any(TeamMatchCallupAudit.class));
    }

    @Test
    void refusesToPublishAnEmptyDraft() {
        TeamMatchCallupResource resource = resource();
        UUID teamId = UUID.randomUUID();
        UUID matchId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Team team = team(teamId);
        TeamMatchCallup callup = TeamMatchCallup.builder()
                .id(UUID.randomUUID()).team(team).teamMatch(match(matchId, team)).status("DRAFT").build();

        authorizeAdmin(resource, team, actorId);
        PanacheQuery<TeamMatchCallup> callupQuery = mock(PanacheQuery.class);
        doReturn(callupQuery).when(resource.callups).find(anyString(), any(Object[].class));
        when(callupQuery.firstResult()).thenReturn(callup);
        when(resource.players.count(anyString(), any(Object[].class))).thenReturn(0L);

        assertThrows(BadRequestException.class, () -> resource.publish(teamId, matchId));
        assertEquals("DRAFT", callup.getStatus());
        verifyNoInteractions(resource.notificationService);
    }

    @Test
    void updatesExistingDraftPlayerWithoutInsertingDuplicateMembership() {
        TeamMatchCallupResource resource = resource();
        UUID teamId = UUID.randomUUID();
        UUID matchId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID membershipId = UUID.randomUUID();
        Team team = team(teamId);
        TeamMatchCallup callup = TeamMatchCallup.builder()
                .id(UUID.randomUUID()).team(team).teamMatch(match(matchId, team)).status("DRAFT").build();
        TeamMembership membership = TeamMembership.builder()
                .id(membershipId).team(team).user(user(UUID.randomUUID(), "player"))
                .status("ACTIVE").build();
        TeamMatchCallupPlayer existing = TeamMatchCallupPlayer.builder()
                .id(UUID.randomUUID()).callup(callup).teamMembership(membership)
                .lineupRole("UNASSIGNED").responseStatus("PENDING").build();

        authorizeAdmin(resource, team, actorId);
        PanacheQuery<TeamMatchCallup> callupQuery = mock(PanacheQuery.class);
        doReturn(callupQuery).when(resource.callups).find(anyString(), any(Object[].class));
        when(callupQuery.firstResult()).thenReturn(callup);
        when(resource.teamMemberships.findById(membershipId)).thenReturn(membership);
        PanacheQuery<TeamMatchCallupPlayer> playerQuery = mock(PanacheQuery.class);
        doReturn(playerQuery).when(resource.players).find(anyString(), any(Object[].class));
        when(playerQuery.list()).thenReturn(List.of(existing));
        when(resource.users.findById(actorId)).thenReturn(user(actorId, "coach"));

        Response response = resource.updateDraft(teamId, matchId, Map.of(
                "notes", "Ritrovo alle 17:30",
                "players", List.of(Map.of("membershipId", membershipId.toString(), "lineupRole", "STARTER"))
        ));

        assertEquals(200, response.getStatus());
        assertEquals("STARTER", existing.getLineupRole());
        verify(resource.players, never()).persist(any(TeamMatchCallupPlayer.class));
        verify(resource.players, never()).delete(any(TeamMatchCallupPlayer.class));
        verify(resource.audits).persist(any(TeamMatchCallupAudit.class));
    }

    @Test
    void refusesTrainerMembershipInPlayerCallup() {
        TeamMatchCallupResource resource = resource();
        UUID teamId = UUID.randomUUID();
        UUID matchId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        UUID membershipId = UUID.randomUUID();
        Team team = team(teamId);
        TeamMatchCallup callup = TeamMatchCallup.builder()
                .id(UUID.randomUUID()).team(team).teamMatch(match(matchId, team)).status("DRAFT").build();
        TeamMembership trainerMembership = TeamMembership.builder()
                .id(membershipId).team(team).user(user(UUID.randomUUID(), "trainer"))
                .membershipRole("TRAINER").status("ACTIVE").build();

        authorizeAdmin(resource, team, actorId);
        PanacheQuery<TeamMatchCallup> callupQuery = mock(PanacheQuery.class);
        doReturn(callupQuery).when(resource.callups).find(anyString(), any(Object[].class));
        when(callupQuery.firstResult()).thenReturn(callup);
        PanacheQuery<TeamMatchCallupPlayer> currentPlayersQuery = mock(PanacheQuery.class);
        doReturn(currentPlayersQuery).when(resource.players).find(anyString(), any(Object[].class));
        when(currentPlayersQuery.list()).thenReturn(List.of());
        when(resource.teamMemberships.findById(membershipId)).thenReturn(trainerMembership);

        assertThrows(BadRequestException.class, () -> resource.updateDraft(teamId, matchId, Map.of(
                "players", List.of(Map.of("membershipId", membershipId.toString(), "lineupRole", "STARTER"))
        )));
        verify(resource.players, never()).persist(any(TeamMatchCallupPlayer.class));
    }

    @Test
    void refusesTrainerResponseToPlayerCallup() {
        TeamMatchCallupResource resource = resource();
        UUID teamId = UUID.randomUUID();
        UUID matchId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Team team = team(teamId);
        TeamMatchCallup callup = TeamMatchCallup.builder()
                .id(UUID.randomUUID()).team(team).teamMatch(match(matchId, team)).status("PUBLISHED").build();
        TeamMembership trainerMembership = TeamMembership.builder()
                .id(UUID.randomUUID()).team(team).user(user(actorId, "trainer"))
                .membershipRole("TRAINER").status("ACTIVE").build();

        authorizeAdmin(resource, team, actorId);
        PanacheQuery<TeamMatchCallup> callupQuery = mock(PanacheQuery.class);
        doReturn(callupQuery).when(resource.callups).find(anyString(), any(Object[].class));
        when(callupQuery.firstResult()).thenReturn(callup);
        PanacheQuery<TeamMembership> membershipQuery = mock(PanacheQuery.class);
        doReturn(membershipQuery).when(resource.teamMemberships).find(anyString(), any(Object[].class));
        when(membershipQuery.firstResult()).thenReturn(trainerMembership);

        assertThrows(ForbiddenException.class, () -> resource.respond(teamId, matchId,
                Map.of("responseStatus", "AVAILABLE")));
        verify(resource.players, never()).find(anyString(), any(Object[].class));
    }

    private TeamMatchCallupResource resource() {
        TeamMatchCallupResource resource = new TeamMatchCallupResource();
        resource.teams = mock(TeamRepository.class);
        resource.matches = mock(TeamMatchRepository.class);
        resource.teamMemberships = mock(TeamMembershipRepository.class);
        resource.callups = mock(TeamMatchCallupRepository.class);
        resource.players = mock(TeamMatchCallupPlayerRepository.class);
        resource.audits = mock(TeamMatchCallupAuditRepository.class);
        resource.organizationMemberships = mock(OrganizationMembershipRepository.class);
        resource.users = mock(UserRepository.class);
        resource.security = mock(RoleBasedSecurityService.class);
        resource.notificationService = mock(NotificationService.class);
        return resource;
    }

    private void authorizeAdmin(TeamMatchCallupResource resource, Team team, UUID actorId) {
        when(resource.security.getCurrentUserId()).thenReturn(actorId);
        when(resource.security.hasRole(UserRole.ADMIN)).thenReturn(true);
        when(resource.teams.findById(team.getId())).thenReturn(team);
    }

    private Team team(UUID teamId) {
        Organization organization = Organization.builder().id(UUID.randomUUID()).status("ACTIVE").build();
        return Team.builder().id(teamId).organization(organization).status("ACTIVE").build();
    }

    private TeamMatch match(UUID matchId, Team team) {
        return TeamMatch.builder().id(matchId).team(team).opponentName("Falcons")
                .startsAt(OffsetDateTime.parse("2027-01-15T18:30:00+01:00"))
                .homeAway("HOME").status("SCHEDULED").build();
    }

    private User user(UUID id, String username) {
        return User.builder().id(id).username(username).displayName(username)
                .email(username + "@example.test").publicProfile(true).build();
    }
}
