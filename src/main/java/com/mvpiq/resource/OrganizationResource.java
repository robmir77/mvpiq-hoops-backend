package com.mvpiq.resource;

import com.mvpiq.dto.ApiResponse;
import com.mvpiq.enums.UserRole;
import com.mvpiq.model.Organization;
import com.mvpiq.model.OrganizationMembership;
import com.mvpiq.model.Sport;
import com.mvpiq.model.Team;
import com.mvpiq.model.TeamMembership;
import com.mvpiq.model.User;
import com.mvpiq.repositories.OrganizationMembershipRepository;
import com.mvpiq.repositories.OrganizationRepository;
import com.mvpiq.repositories.SportRepository;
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
import java.net.URI;
import java.util.*;

@Path("/api")
@Authenticated
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class OrganizationResource {

    @Inject OrganizationRepository organizations;
    @Inject OrganizationMembershipRepository organizationMemberships;
    @Inject TeamRepository teams;
    @Inject TeamMembershipRepository teamMemberships;
    @Inject SportRepository sports;
    @Inject UserRepository users;
    @Inject RoleBasedSecurityService security;

    @POST
    @Path("/organizations")
    @Transactional
    public Response createOrganization(Map<String, Object> body) {
        UUID actorId = requireUser();
        if (!security.hasRole(UserRole.TRAINER) && !security.hasRole(UserRole.ADMIN)) {
            throw new ForbiddenException("TRAINER or ADMIN role required to create an organization");
        }
        String name = requiredText(body, "name", 150);
        String slug = normalizeSlug(optionalText(body, "slug") == null ? name : optionalText(body, "slug"));
        if (slug.length() > 180) throw new BadRequestException("slug must be at most 180 characters");
        if (organizations.findBySlug(slug).isPresent()) throw new ClientErrorException("Organization slug already exists", Response.Status.CONFLICT);

        String type = optionalText(body, "organizationType");
        if (type == null) type = "OTHER";
        if (!Set.of("CLUB", "ACADEMY", "SCHOOL", "FEDERATION", "OTHER").contains(type)) {
            throw new BadRequestException("Invalid organizationType");
        }

        User creator = users.findById(actorId);
        if (creator == null) throw new NotAuthorizedException("Authenticated user not found");

        Organization organization = Organization.builder()
                .name(name).slug(slug).organizationType(type).status("ACTIVE").createdBy(creator).build();
        organizations.persist(organization);

        OrganizationMembership owner = OrganizationMembership.builder()
                .organization(organization).user(creator).membershipRole("OWNER").status("ACTIVE")
                .startsAt(OffsetDateTime.now()).invitedBy(creator).build();
        organizationMemberships.persist(owner);

        return Response.status(Response.Status.CREATED)
                .entity(ApiResponse.success(organizationView(organization), "Organization created")).build();
    }

    @GET
    @Path("/organizations/mine")
    @Transactional
    public Response getMyOrganizations() {
        UUID actorId = requireUser();
        List<OrganizationMembership> memberships = organizationMemberships.find(
                "user.id = ?1 and status = 'ACTIVE' order by createdAt desc", actorId).list();
        List<Map<String, Object>> result = memberships.stream()
                .filter(m -> isCurrent(m.getStartsAt(), m.getEndsAt()))
                .filter(m -> m.getOrganization() != null && "ACTIVE".equals(m.getOrganization().getStatus()))
                .map(m -> {
                    Map<String, Object> item = organizationView(m.getOrganization());
                    item.put("membershipRole", m.getMembershipRole());
                    return item;
                }).toList();
        return Response.ok(ApiResponse.success(result, "Organizations retrieved")).build();
    }

    @POST
    @Path("/organizations/{organizationId}/members")
    @Transactional
    public Response addOrganizationMember(@PathParam("organizationId") UUID organizationId,
                                          Map<String, Object> body) {
        UUID actorId = requireUser();
        Organization organization = requireOrganization(organizationId);
        requireOrganizationManager(organization, actorId);
        UUID targetId = requiredUuid(body, "userId");
        User target = users.findById(targetId);
        if (target == null) throw new NotFoundException("User not found");

        String role = optionalText(body, "membershipRole");
        if (role == null) role = "MEMBER";
        if (!Set.of("MEMBER", "TRAINER", "PLAYER", "ADMIN").contains(role)) {
            throw new BadRequestException("Invalid membershipRole");
        }
        Optional<OrganizationMembership> existing = organizationMemberships.find(
                "organization.id = ?1 and user.id = ?2 and status = 'ACTIVE'", organizationId, targetId)
                .firstResultOptional();
        if (existing.isPresent()) throw new ClientErrorException("User is already an active organization member", Response.Status.CONFLICT);

        User actor = users.findById(actorId);
        OrganizationMembership membership = OrganizationMembership.builder()
                .organization(organization).user(target).membershipRole(role).status("ACTIVE")
                .startsAt(OffsetDateTime.now()).invitedBy(actor).build();
        organizationMemberships.persist(membership);
        return Response.status(Response.Status.CREATED)
                .entity(ApiResponse.success(membershipView(membership), "Organization member added")).build();
    }

    @GET
    @Path("/organizations/{organizationId}/members")
    @Transactional
    public Response getOrganizationMembers(@PathParam("organizationId") UUID organizationId) {
        UUID actorId = requireUser();
        Organization organization = requireOrganization(organizationId);
        requireOrganizationMember(organization, actorId);
        List<OrganizationMembership> memberships = organizationMemberships.find(
                "organization.id = ?1 and status = 'ACTIVE' order by createdAt", organizationId).list();
        List<Map<String, Object>> result = memberships.stream()
                .filter(m -> isCurrent(m.getStartsAt(), m.getEndsAt()))
                .map(this::membershipView).toList();
        return Response.ok(ApiResponse.success(result, "Organization members retrieved")).build();
    }

    @GET
    @Path("/organizations/{organizationId}/teams")
    @Transactional
    public Response getOrganizationTeams(@PathParam("organizationId") UUID organizationId) {
        UUID actorId = requireUser();
        Organization organization = requireOrganization(organizationId);
        requireOrganizationMember(organization, actorId);
        List<Team> result = teams.find(
                "organization.id = ?1 and status = 'ACTIVE' order by name", organizationId).list();
        return Response.ok(ApiResponse.success(result.stream().map(this::teamView).toList(),
                "Organization teams retrieved")).build();
    }

    @POST
    @Path("/organizations/{organizationId}/teams")
    @Transactional
    public Response createTeam(@PathParam("organizationId") UUID organizationId, Map<String, Object> body) {
        UUID actorId = requireUser();
        Organization organization = requireOrganization(organizationId);
        requireOrganizationManager(organization, actorId);

        String name = requiredText(body, "name", 120);
        String sportCode = requiredText(body, "sportCode", 50).toUpperCase(Locale.ROOT);
        Sport sport = sports.findByCode(sportCode)
                .filter(s -> Boolean.TRUE.equals(s.getActive()))
                .orElseThrow(() -> new BadRequestException("Unknown or inactive sportCode"));

        Team team = Team.builder().organization(organization).sport(sport).name(name)
                .ageGroup(optionalText(body, "ageGroup"))
                .genderCategory(optionalText(body, "genderCategory"))
                .primaryColor(optionalColor(body, "primaryColor", "#FF8C00"))
                .secondaryColor(optionalColor(body, "secondaryColor", "#0B0F1A"))
                .logoUrl(optionalHttpsUrl(body, "logoUrl"))
                .status("ACTIVE").build();
        teams.persist(team);
        return Response.status(Response.Status.CREATED)
                .entity(ApiResponse.success(teamView(team), "Team created")).build();
    }

    @POST
    @Path("/teams/{teamId}/members")
    @Transactional
    public Response addTeamMember(@PathParam("teamId") UUID teamId, Map<String, Object> body) {
        UUID actorId = requireUser();
        Team team = teams.findById(teamId);
        if (team == null || !"ACTIVE".equals(team.getStatus())) throw new NotFoundException("Team not found");
        if (team.getOrganization() == null) throw new BadRequestException("Team is not linked to an organization");
        requireOrganizationManager(team.getOrganization(), actorId);

        UUID targetId = requiredUuid(body, "userId");
        User target = users.findById(targetId);
        if (target == null) throw new NotFoundException("User not found");
        boolean orgMember = organizationMemberships.find(
                "organization.id = ?1 and user.id = ?2 and status = 'ACTIVE'",
                team.getOrganization().getId(), targetId).firstResultOptional()
                .filter(m -> isCurrent(m.getStartsAt(), m.getEndsAt())).isPresent();
        if (!orgMember) throw new BadRequestException("User must be an active organization member first");

        String role = optionalText(body, "membershipRole");
        if (role == null) role = "PLAYER";
        if (!Set.of("PLAYER", "TRAINER").contains(role)) {
            throw new BadRequestException("membershipRole must be PLAYER or TRAINER");
        }
        Optional<TeamMembership> existing = teamMemberships.find(
                "team.id = ?1 and user.id = ?2 and status = 'ACTIVE'", teamId, targetId).firstResultOptional();
        if (existing.isPresent()) throw new ClientErrorException("User is already an active team member", Response.Status.CONFLICT);

        TeamMembership membership = TeamMembership.builder().team(team).user(target)
                .membershipRole(role).jerseyNumber(optionalJerseyNumber(body))
                .status("ACTIVE").startsAt(OffsetDateTime.now())
                .invitedBy(users.findById(actorId)).build();
        teamMemberships.persist(membership);
        return Response.status(Response.Status.CREATED)
                .entity(ApiResponse.success(membershipView(membership), "Team member added")).build();
    }

    @GET
    @Path("/teams/mine")
    @Transactional
    public Response getMyTeams() {
        UUID actorId = requireUser();
        List<TeamMembership> memberships = teamMemberships.find(
                "user.id = ?1 and status = 'ACTIVE' order by createdAt desc", actorId).list();
        List<Map<String, Object>> result = memberships.stream()
                .filter(m -> isCurrent(m.getStartsAt(), m.getEndsAt()))
                .filter(m -> m.getTeam() != null && "ACTIVE".equals(m.getTeam().getStatus()))
                .map(m -> {
                    Map<String, Object> item = teamView(m.getTeam());
                    item.put("membershipRole", m.getMembershipRole());
                    item.put("jerseyNumber", m.getJerseyNumber());
                    return item;
                }).toList();
        return Response.ok(ApiResponse.success(result, "Teams retrieved")).build();
    }

    @GET
    @Path("/teams/{teamId}/members")
    @Transactional
    public Response getTeamMembers(@PathParam("teamId") UUID teamId) {
        UUID actorId = requireUser();
        Team team = teams.findById(teamId);
        if (team == null || !"ACTIVE".equals(team.getStatus())) throw new NotFoundException("Team not found");
        if (team.getOrganization() == null) throw new NotFoundException("Team not found");
        requireOrganizationMember(team.getOrganization(), actorId);
        List<TeamMembership> memberships = teamMemberships.find(
                "team.id = ?1 and status = 'ACTIVE' order by createdAt", teamId).list();
        List<Map<String, Object>> result = memberships.stream()
                .filter(m -> isCurrent(m.getStartsAt(), m.getEndsAt()))
                .map(this::membershipView).toList();
        return Response.ok(ApiResponse.success(result, "Team members retrieved")).build();
    }

    @PUT
    @Path("/teams/{teamId}/members/{membershipId}")
    @Transactional
    public Response updateTeamMember(@PathParam("teamId") UUID teamId,
                                     @PathParam("membershipId") UUID membershipId,
                                     Map<String, Object> body) {
        UUID actorId = requireUser();
        Team team = teams.findById(teamId);
        if (team == null || !"ACTIVE".equals(team.getStatus()) || team.getOrganization() == null) {
            throw new NotFoundException("Team not found");
        }
        requireOrganizationManager(team.getOrganization(), actorId);

        TeamMembership membership = teamMemberships.findById(membershipId);
        if (membership == null || membership.getTeam() == null
                || !teamId.equals(membership.getTeam().getId())
                || !"ACTIVE".equals(membership.getStatus())
                || !isCurrent(membership.getStartsAt(), membership.getEndsAt())) {
            throw new NotFoundException("Active team membership not found");
        }

        String role = requiredText(body, "membershipRole", 30).toUpperCase(Locale.ROOT);
        if (!Set.of("PLAYER", "TRAINER").contains(role)) {
            throw new BadRequestException("membershipRole must be PLAYER or TRAINER");
        }
        membership.setMembershipRole(role);
        membership.setJerseyNumber("PLAYER".equals(role) ? optionalJerseyNumber(body) : null);
        return Response.ok(ApiResponse.success(membershipView(membership), "Team member updated")).build();
    }

    @DELETE
    @Path("/teams/{teamId}/members/{membershipId}")
    @Transactional
    public Response removeTeamMember(@PathParam("teamId") UUID teamId,
                                     @PathParam("membershipId") UUID membershipId) {
        UUID actorId = requireUser();
        Team team = teams.findById(teamId);
        if (team == null || !"ACTIVE".equals(team.getStatus()) || team.getOrganization() == null) {
            throw new NotFoundException("Team not found");
        }
        requireOrganizationManager(team.getOrganization(), actorId);

        TeamMembership membership = teamMemberships.findById(membershipId);
        if (membership == null || membership.getTeam() == null
                || !teamId.equals(membership.getTeam().getId())
                || !"ACTIVE".equals(membership.getStatus())
                || !isCurrent(membership.getStartsAt(), membership.getEndsAt())) {
            throw new NotFoundException("Active team membership not found");
        }

        membership.setStatus("INACTIVE");
        membership.setEndsAt(OffsetDateTime.now());
        return Response.ok(ApiResponse.success(membershipView(membership), "Team member removed")).build();
    }

    private UUID requireUser() {
        UUID id = security.getCurrentUserId();
        if (id == null) throw new NotAuthorizedException("Authentication required");
        return id;
    }

    private Organization requireOrganization(UUID id) {
        Organization organization = organizations.findById(id);
        if (organization == null || !"ACTIVE".equals(organization.getStatus())) {
            throw new NotFoundException("Organization not found");
        }
        return organization;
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

    private String requiredText(Map<String, Object> body, String key, int maxLength) {
        String value = optionalText(body, key);
        if (value == null) throw new BadRequestException(key + " is required");
        if (value.length() > maxLength) throw new BadRequestException(key + " is too long");
        return value;
    }

    private String optionalText(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        String value = body.get(key).toString().trim();
        return value.isEmpty() ? null : value;
    }

    private UUID requiredUuid(Map<String, Object> body, String key) {
        String value = optionalText(body, key);
        if (value == null) throw new BadRequestException(key + " is required");
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException e) { throw new BadRequestException("Invalid " + key); }
    }

    private String normalizeSlug(String value) {
        String slug = value.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (slug.isBlank()) throw new BadRequestException("slug must contain letters or numbers");
        return slug;
    }

    private Map<String, Object> organizationView(Organization organization) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", organization.getId());
        view.put("name", organization.getName());
        view.put("slug", organization.getSlug());
        view.put("organizationType", organization.getOrganizationType());
        view.put("status", organization.getStatus());
        view.put("createdAt", organization.getCreatedAt());
        return view;
    }

    private Map<String, Object> teamView(Team team) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", team.getId());
        view.put("organizationId", team.getOrganization() == null ? null : team.getOrganization().getId());
        view.put("sportCode", team.getSport() == null ? null : team.getSport().getCode());
        view.put("sportName", team.getSport() == null ? null : team.getSport().getName());
        view.put("name", team.getName());
        view.put("primaryColor", team.getPrimaryColor());
        view.put("secondaryColor", team.getSecondaryColor());
        view.put("logoUrl", team.getLogoUrl());
        view.put("ageGroup", team.getAgeGroup());
        view.put("genderCategory", team.getGenderCategory());
        view.put("status", team.getStatus());
        return view;
    }

    private Map<String, Object> membershipView(OrganizationMembership membership) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", membership.getId());
        view.put("organizationId", membership.getOrganization().getId());
        view.put("userId", membership.getUser().getId());
        view.put("username", membership.getUser().getUsername());
        view.put("displayName", membership.getUser().getDisplayName());
        view.put("avatarUrl", visibleAvatarUrl(membership.getUser()));
        view.put("membershipRole", membership.getMembershipRole());
        view.put("status", membership.getStatus());
        return view;
    }

    private Map<String, Object> membershipView(TeamMembership membership) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", membership.getId());
        view.put("teamId", membership.getTeam().getId());
        view.put("userId", membership.getUser().getId());
        view.put("username", membership.getUser().getUsername());
        view.put("displayName", membership.getUser().getDisplayName());
        view.put("avatarUrl", visibleAvatarUrl(membership.getUser()));
        view.put("membershipRole", membership.getMembershipRole());
        view.put("jerseyNumber", membership.getJerseyNumber());
        view.put("status", membership.getStatus());
        return view;
    }
    private String visibleAvatarUrl(User user) {
        return user != null && Boolean.TRUE.equals(user.getPublicProfile())
                ? user.getAvatarUrl()
                : null;
    }

    private String optionalColor(Map<String, Object> body, String key, String defaultValue) {
        String value = optionalText(body, key);
        if (value == null) return defaultValue;
        if (!value.matches("^#[0-9A-Fa-f]{6}$")) {
            throw new BadRequestException(key + " must be a six-digit hex color (for example #FF8C00)");
        }
        return value.toUpperCase(Locale.ROOT);
    }

    private String optionalHttpsUrl(Map<String, Object> body, String key) {
        String value = optionalText(body, key);
        if (value == null) return null;
        if (value.length() > 2048) throw new BadRequestException(key + " is too long");
        try {
            URI uri = URI.create(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
                throw new BadRequestException(key + " must be a valid HTTPS URL");
            }
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException(key + " must be a valid HTTPS URL");
        }
        return value;
    }

    private Integer optionalJerseyNumber(Map<String, Object> body) {
        if (body == null || body.get("jerseyNumber") == null || body.get("jerseyNumber").toString().isBlank()) return null;
        try {
            int value = Integer.parseInt(body.get("jerseyNumber").toString());
            if (value < 0 || value > 99) throw new BadRequestException("jerseyNumber must be between 0 and 99");
            return value;
        } catch (NumberFormatException ex) {
            throw new BadRequestException("jerseyNumber must be a whole number between 0 and 99");
        }
    }

}
