package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.Organization;
import com.mvpiq.model.Team;
import com.mvpiq.model.TeamMatch;
import com.mvpiq.model.TeamMembership;
import com.mvpiq.model.User;
import com.mvpiq.repositories.OrganizationMembershipRepository;
import com.mvpiq.repositories.TeamMatchRepository;
import com.mvpiq.repositories.TeamMembershipRepository;
import com.mvpiq.repositories.TeamRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.security.RoleBasedSecurityService;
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

class TeamMatchResourceTest {

    @Test
    void createsScheduledMatchForOrganizationAdmin() {
        TeamMatchResource resource = resource();
        UUID teamId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Organization organization = Organization.builder().id(UUID.randomUUID()).status("ACTIVE").build();
        Team team = Team.builder().id(teamId).organization(organization).status("ACTIVE").build();
        User actor = new User();
        actor.setId(actorId);

        when(resource.security.getCurrentUserId()).thenReturn(actorId);
        when(resource.security.hasRole(UserRole.ADMIN)).thenReturn(true);
        when(resource.teams.findById(teamId)).thenReturn(team);
        when(resource.users.findById(actorId)).thenReturn(actor);

        Response response = resource.create(teamId, Map.of(
                "opponentName", "Falcons",
                "startsAt", "2027-01-15T18:30:00+01:00",
                "homeAway", "AWAY"
        ));

        assertEquals(201, response.getStatus());
        Map<?, ?> view = (Map<?, ?>) response.getEntity();
        assertEquals("Falcons", view.get("opponentName"));
        assertEquals("AWAY", view.get("homeAway"));
        assertEquals("SCHEDULED", view.get("status"));
        verify(resource.matches).persist(any(TeamMatch.class));
    }

    @Test
    void rejectsCompletedStatusUntilRefereeWorkflowExists() {
        TeamMatchResource resource = resource();
        UUID teamId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Organization organization = Organization.builder().id(UUID.randomUUID()).status("ACTIVE").build();
        Team team = Team.builder().id(teamId).organization(organization).status("ACTIVE").build();
        User actor = new User();
        actor.setId(actorId);

        when(resource.security.getCurrentUserId()).thenReturn(actorId);
        when(resource.security.hasRole(UserRole.ADMIN)).thenReturn(true);
        when(resource.teams.findById(teamId)).thenReturn(team);
        when(resource.users.findById(actorId)).thenReturn(actor);

        assertThrows(BadRequestException.class, () -> resource.create(teamId, Map.of(
                "opponentName", "Falcons",
                "startsAt", "2027-01-15T18:30:00+01:00",
                "status", "COMPLETED"
        )));
        verify(resource.matches, never()).persist(any(TeamMatch.class));
    }

    @Test
    void rejectsEndTimeNotAfterStartTime() {
        TeamMatchResource resource = resource();
        UUID teamId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Organization organization = Organization.builder().id(UUID.randomUUID()).status("ACTIVE").build();
        Team team = Team.builder().id(teamId).organization(organization).status("ACTIVE").build();
        User actor = new User();
        actor.setId(actorId);

        when(resource.security.getCurrentUserId()).thenReturn(actorId);
        when(resource.security.hasRole(UserRole.ADMIN)).thenReturn(true);
        when(resource.teams.findById(teamId)).thenReturn(team);
        when(resource.users.findById(actorId)).thenReturn(actor);

        assertThrows(BadRequestException.class, () -> resource.create(teamId, Map.of(
                "opponentName", "Falcons",
                "startsAt", "2027-01-15T18:30:00+01:00",
                "endsAt", "2027-01-15T18:30:00+01:00"
        )));
        verify(resource.matches, never()).persist(any(TeamMatch.class));
    }

    @Test
    void rejectsCalendarReadForNonMember() {
        TeamMatchResource resource = resource();
        UUID teamId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Organization organization = Organization.builder().id(UUID.randomUUID()).status("ACTIVE").build();
        Team team = Team.builder().id(teamId).organization(organization).status("ACTIVE").build();
        @SuppressWarnings("unchecked")
        PanacheQuery<TeamMembership> teamMembershipQuery = mock(PanacheQuery.class);
        @SuppressWarnings("unchecked")
        PanacheQuery<com.mvpiq.model.OrganizationMembership> membershipQuery = mock(PanacheQuery.class);

        when(resource.security.getCurrentUserId()).thenReturn(actorId);
        when(resource.security.hasRole(UserRole.ADMIN)).thenReturn(false);
        when(resource.teams.findById(teamId)).thenReturn(team);
        doReturn(teamMembershipQuery).when(resource.teamMemberships).find(anyString(), any(Object[].class));
        when(teamMembershipQuery.firstResult()).thenReturn(null);
        doReturn(membershipQuery).when(resource.organizationMemberships).find(anyString(), any(Object[].class));
        when(membershipQuery.firstResult()).thenReturn(null);

        assertThrows(ForbiddenException.class, () -> resource.list(teamId, null, null));
        verifyNoInteractions(resource.matches);
    }

    @Test
    void allowsActiveTeamMemberToReadCalendarWithoutOrganizationMembership() {
        TeamMatchResource resource = resource();
        UUID teamId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Organization organization = Organization.builder().id(UUID.randomUUID()).status("ACTIVE").build();
        Team team = Team.builder().id(teamId).organization(organization).status("ACTIVE").build();
        TeamMembership membership = TeamMembership.builder().status("ACTIVE").build();
        PanacheQuery<TeamMembership> membershipQuery = mock(PanacheQuery.class);
        PanacheQuery<TeamMatch> matchesQuery = mock(PanacheQuery.class);
        when(resource.security.getCurrentUserId()).thenReturn(actorId);
        when(resource.security.hasRole(UserRole.ADMIN)).thenReturn(false);
        when(resource.teams.findById(teamId)).thenReturn(team);
        doReturn(membershipQuery).when(resource.teamMemberships).find(anyString(), any(Object[].class));
        when(membershipQuery.firstResult()).thenReturn(membership);
        when(resource.matches.find(anyString(), eq(teamId))).thenReturn(matchesQuery);
        when(matchesQuery.list()).thenReturn(List.of(match(team, "Falcons", "2027-01-15T18:30:00+01:00")));

        Response response = resource.list(teamId, null, null);

        assertEquals(200, response.getStatus());
        assertEquals(1, ((List<?>) response.getEntity()).size());
        verifyNoInteractions(resource.organizationMemberships);
    }

    @Test
    void listsOnlyMatchesWithinRequestedDateRange() {
        TeamMatchResource resource = resource();
        UUID teamId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Organization organization = Organization.builder().id(UUID.randomUUID()).status("ACTIVE").build();
        Team team = Team.builder().id(teamId).organization(organization).status("ACTIVE").build();
        TeamMatch inside = match(team, "Inside", "2027-01-15T18:30:00+01:00");
        TeamMatch before = match(team, "Before", "2027-01-01T18:30:00+01:00");
        TeamMatch after = match(team, "After", "2027-02-01T18:30:00+01:00");
        @SuppressWarnings("unchecked")
        PanacheQuery<TeamMatch> query = mock(PanacheQuery.class);

        when(resource.security.getCurrentUserId()).thenReturn(actorId);
        when(resource.security.hasRole(UserRole.ADMIN)).thenReturn(true);
        when(resource.teams.findById(teamId)).thenReturn(team);
        when(resource.matches.find(anyString(), eq(teamId))).thenReturn(query);
        when(query.list()).thenReturn(List.of(before, inside, after));

        Response response = resource.list(teamId,
                "2027-01-10T00:00:00+01:00", "2027-01-20T23:59:59+01:00");

        assertEquals(200, response.getStatus());
        List<?> results = (List<?>) response.getEntity();
        assertEquals(1, results.size());
        assertEquals("Inside", ((Map<?, ?>) results.get(0)).get("opponentName"));
    }

    private TeamMatch match(Team team, String opponent, String startsAt) {
        TeamMatch match = new TeamMatch();
        match.setId(UUID.randomUUID());
        match.setTeam(team);
        match.setOpponentName(opponent);
        match.setStartsAt(OffsetDateTime.parse(startsAt));
        match.setHomeAway("HOME");
        match.setStatus("SCHEDULED");
        return match;
    }

    private TeamMatchResource resource() {
        TeamMatchResource resource = new TeamMatchResource();
        resource.teams = mock(TeamRepository.class);
        resource.matches = mock(TeamMatchRepository.class);
        resource.teamMemberships = mock(TeamMembershipRepository.class);
        resource.organizationMemberships = mock(OrganizationMembershipRepository.class);
        resource.users = mock(UserRepository.class);
        resource.security = mock(RoleBasedSecurityService.class);
        return resource;
    }
}
