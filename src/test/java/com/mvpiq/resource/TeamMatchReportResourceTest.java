package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.*;
import com.mvpiq.repositories.*;
import com.mvpiq.security.RoleBasedSecurityService;
import com.mvpiq.service.StorageDeletionOutboxService;
import com.mvpiq.service.SupabaseStorageService;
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

class TeamMatchReportResourceTest {

    @Test
    void rejectsFractionalFinalScores() {
        Fixture f = fixture(null);
        assertThrows(BadRequestException.class, () -> f.resource.create(
                f.team.getId(), f.match.getId(), Map.of("homeScore", 12.5, "awayScore", 10)));
        verify(f.resource.reports, never()).persist(any(TeamMatchReport.class));
    }

    @Test
    void rejectsFractionalPeriodScores() {
        Fixture f = fixture(null);
        assertThrows(BadRequestException.class, () -> f.resource.create(
                f.team.getId(), f.match.getId(), Map.of(
                        "homeScore", 12, "awayScore", 10,
                        "periodScores", List.of(Map.of("period", 1, "homeScore", 3.5, "awayScore", 2)))));
        verify(f.resource.reports, never()).persist(any(TeamMatchReport.class));
    }

    @Test
    void submissionRequiresBothFinalScores() {
        TeamMatchReport report = report();
        Fixture f = fixture(report);

        assertThrows(BadRequestException.class, () -> f.resource.submit(f.team.getId(), f.match.getId()));

        assertEquals("DRAFT", report.getStatus());
        assertEquals("SCHEDULED", f.match.getStatus());
        verify(f.resource.notificationService, never()).createNotificationWithoutPush(
                any(), anyString(), anyString(), any(), anyMap());
    }

    @Test
    void submissionCompletesMatchAndRecordsAuditEvent() {
        TeamMatchReport report = report();
        report.setHomeScore(82);
        report.setAwayScore(76);
        Fixture f = fixture(report);
        PanacheQuery<TeamMembership> teamQuery = mock(PanacheQuery.class);
        PanacheQuery<OrganizationMembership> organizationQuery = mock(PanacheQuery.class);
        doReturn(teamQuery).when(f.resource.teamMemberships).find(anyString(), any(Object[].class));
        doReturn(organizationQuery).when(f.resource.organizationMemberships).find(anyString(), any(Object[].class));
        when(teamQuery.list()).thenReturn(List.of());
        when(organizationQuery.list()).thenReturn(List.of());

        Response response = f.resource.submit(f.team.getId(), f.match.getId());

        assertEquals(200, response.getStatus());
        assertEquals("SUBMITTED", report.getStatus());
        assertEquals("COMPLETED", f.match.getStatus());
        assertNotNull(report.getSubmittedAt());
        assertNotNull(report.getSubmittedBy());
        org.mockito.ArgumentCaptor<TeamMatchReportEvent> eventCaptor =
                org.mockito.ArgumentCaptor.forClass(TeamMatchReportEvent.class);
        verify(f.resource.reportEvents).persist(eventCaptor.capture());
        assertEquals("SUBMITTED", eventCaptor.getValue().getEventType());
    }

    @Test
    void confirmationRejectsNonOrganizationAdmin() {
        TeamMatchReport report = report();
        report.setStatus("SUBMITTED");
        Fixture f = fixture(report);
        when(f.resource.security.hasRole(UserRole.ADMIN)).thenReturn(false);
        PanacheQuery<OrganizationMembership> organizationQuery = mock(PanacheQuery.class);
        doReturn(organizationQuery).when(f.resource.organizationMemberships).find(anyString(), any(Object[].class));
        when(organizationQuery.firstResult()).thenReturn(null);

        assertThrows(ForbiddenException.class, () -> f.resource.confirm(f.team.getId(), f.match.getId()));
        assertEquals("SUBMITTED", report.getStatus());
        verify(f.resource.reportEvents, never()).persist(any(TeamMatchReportEvent.class));
    }

    private Fixture fixture(TeamMatchReport existingReport) {
        UUID teamId = UUID.randomUUID();
        UUID matchId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Organization organization = Organization.builder().id(UUID.randomUUID()).status("ACTIVE").build();
        Team team = Team.builder().id(teamId).organization(organization).status("ACTIVE").build();
        TeamMatch match = TeamMatch.builder().id(matchId).team(team).opponentName("Falcons")
                .startsAt(OffsetDateTime.parse("2027-01-15T18:30:00+01:00"))
                .homeAway("HOME").status("SCHEDULED").build();
        User actor = User.builder().id(actorId).username("coach").displayName("Coach")
                .email("coach@example.test").build();

        TeamMatchReportResource resource = new TeamMatchReportResource();
        resource.teams = mock(TeamRepository.class);
        resource.matches = mock(TeamMatchRepository.class);
        resource.reports = mock(TeamMatchReportRepository.class);
        resource.reportEvents = mock(TeamMatchReportEventRepository.class);
        resource.teamMemberships = mock(TeamMembershipRepository.class);
        resource.organizationMemberships = mock(OrganizationMembershipRepository.class);
        resource.users = mock(UserRepository.class);
        resource.security = mock(RoleBasedSecurityService.class);
        resource.notificationService = mock(NotificationService.class);
        resource.storageService = mock(SupabaseStorageService.class);
        resource.storageDeletionOutboxService = mock(StorageDeletionOutboxService.class);

        when(resource.security.getCurrentUserId()).thenReturn(actorId);
        when(resource.security.hasRole(UserRole.ADMIN)).thenReturn(true);
        when(resource.teams.findById(teamId)).thenReturn(team);
        when(resource.users.findById(actorId)).thenReturn(actor);
        if (existingReport != null) {
            existingReport.setTeam(team);
            existingReport.setTeamMatch(match);
        }

        PanacheQuery<TeamMatch> matchQuery = mock(PanacheQuery.class);
        doReturn(matchQuery).when(resource.matches).find(anyString(), any(Object[].class));
        when(matchQuery.firstResult()).thenReturn(match);

        PanacheQuery<TeamMatchReport> reportQuery = mock(PanacheQuery.class);
        doReturn(reportQuery).when(resource.reports).find(anyString(), any(Object[].class));
        when(reportQuery.firstResult()).thenReturn(existingReport);
        when(resource.reportEvents.findByReport(any())).thenReturn(List.of());

        return new Fixture(resource, team, match);
    }

    private TeamMatchReport report() {
        UUID reportId = UUID.randomUUID();
        UUID teamId = UUID.randomUUID();
        UUID matchId = UUID.randomUUID();
        Organization organization = Organization.builder().id(UUID.randomUUID()).status("ACTIVE").build();
        Team team = Team.builder().id(teamId).organization(organization).status("ACTIVE").build();
        TeamMatch match = TeamMatch.builder().id(matchId).team(team).opponentName("Falcons")
                .startsAt(OffsetDateTime.parse("2027-01-15T18:30:00+01:00"))
                .homeAway("HOME").status("SCHEDULED").build();
        return TeamMatchReport.builder().id(reportId).team(team).teamMatch(match)
                .createdBy(User.builder().id(UUID.randomUUID()).username("creator").build())
                .status("DRAFT").build();
    }

    private record Fixture(TeamMatchReportResource resource, Team team, TeamMatch match) {}
}
