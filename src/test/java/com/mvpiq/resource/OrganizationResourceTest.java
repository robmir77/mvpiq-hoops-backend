package com.mvpiq.resource;

import com.mvpiq.enums.UserRole;
import com.mvpiq.model.Organization;
import com.mvpiq.model.OrganizationMembership;
import com.mvpiq.model.Sport;
import com.mvpiq.model.Team;
import com.mvpiq.model.User;
import com.mvpiq.repositories.OrganizationMembershipRepository;
import com.mvpiq.repositories.OrganizationRepository;
import com.mvpiq.repositories.SportRepository;
import com.mvpiq.repositories.TeamMembershipRepository;
import com.mvpiq.repositories.TeamRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.security.RoleBasedSecurityService;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class OrganizationResourceTest {

    @Test
    void organizationCreationRequiresTrainerOrAdminRole() {
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        OrganizationResource resource = resource(security);
        UUID userId = UUID.randomUUID();

        when(security.getCurrentUserId()).thenReturn(userId);
        when(security.hasRole(UserRole.TRAINER)).thenReturn(false);
        when(security.hasRole(UserRole.ADMIN)).thenReturn(false);

        assertThrows(ForbiddenException.class,
                () -> resource.createOrganization(Map.of("name", "Test Club")));
        verifyNoInteractions(resource.organizations, resource.organizationMemberships, resource.users);
    }

    @Test
    void organizationCreationCreatesOwnerMembershipForAuthenticatedUser() {
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        OrganizationResource resource = resource(security);
        UUID userId = UUID.randomUUID();
        User creator = new User();
        creator.setId(userId);

        when(security.getCurrentUserId()).thenReturn(userId);
        when(security.hasRole(UserRole.TRAINER)).thenReturn(true);
        when(resource.organizations.findBySlug("test-club")).thenReturn(Optional.empty());
        when(resource.users.findById(userId)).thenReturn(creator);

        Response response = resource.createOrganization(Map.of("name", "Test Club"));

        assertEquals(201, response.getStatus());
        verify(resource.organizations).persist(any(Organization.class));
        ArgumentCaptor<OrganizationMembership> membershipCaptor =
                ArgumentCaptor.forClass(OrganizationMembership.class);
        verify(resource.organizationMemberships).persist(membershipCaptor.capture());
        OrganizationMembership membership = membershipCaptor.getValue();
        assertEquals("OWNER", membership.getMembershipRole());
        assertEquals("ACTIVE", membership.getStatus());
        assertSame(creator, membership.getUser());
    }


    @Test
    void teamCreationPersistsSelectedBrandColors() {
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        OrganizationResource resource = resource(security);
        UUID organizationId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Organization organization = Organization.builder().id(organizationId).status("ACTIVE").build();
        Sport basketball = Sport.builder().code("BASKETBALL").name("Basketball").active(true).build();

        when(security.getCurrentUserId()).thenReturn(userId);
        when(security.hasRole(UserRole.ADMIN)).thenReturn(true);
        when(resource.organizations.findById(organizationId)).thenReturn(organization);
        when(resource.sports.findByCode("BASKETBALL")).thenReturn(Optional.of(basketball));

        resource.createTeam(organizationId, Map.of(
                "name", "Validation Team",
                "sportCode", "BASKETBALL",
                "primaryColor", "#123456",
                "secondaryColor", "#ABCDEF"
        ));

        ArgumentCaptor<Team> teamCaptor = ArgumentCaptor.forClass(Team.class);
        verify(resource.teams).persist(teamCaptor.capture());
        assertEquals("#123456", teamCaptor.getValue().getPrimaryColor());
        assertEquals("#ABCDEF", teamCaptor.getValue().getSecondaryColor());
    }

    @Test
    void teamCreationRejectsInvalidBrandColor() {
        RoleBasedSecurityService security = mock(RoleBasedSecurityService.class);
        OrganizationResource resource = resource(security);
        UUID organizationId = UUID.randomUUID();
        Organization organization = Organization.builder().id(organizationId).status("ACTIVE").build();
        Sport basketball = Sport.builder().code("BASKETBALL").name("Basketball").active(true).build();

        when(security.getCurrentUserId()).thenReturn(UUID.randomUUID());
        when(security.hasRole(UserRole.ADMIN)).thenReturn(true);
        when(resource.organizations.findById(organizationId)).thenReturn(organization);
        when(resource.sports.findByCode("BASKETBALL")).thenReturn(Optional.of(basketball));

        assertThrows(BadRequestException.class, () -> resource.createTeam(organizationId, Map.of(
                "name", "Validation Team",
                "sportCode", "BASKETBALL",
                "primaryColor", "orange"
        )));
        verify(resource.teams, never()).persist(any(Team.class));
    }

    private OrganizationResource resource(RoleBasedSecurityService security) {
        OrganizationResource resource = new OrganizationResource();
        resource.organizations = mock(OrganizationRepository.class);
        resource.organizationMemberships = mock(OrganizationMembershipRepository.class);
        resource.teams = mock(TeamRepository.class);
        resource.teamMemberships = mock(TeamMembershipRepository.class);
        resource.sports = mock(SportRepository.class);
        resource.users = mock(UserRepository.class);
        resource.security = security;
        return resource;
    }
}
