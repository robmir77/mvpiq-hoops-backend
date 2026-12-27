package com.mvpiq.resource;

import com.mvpiq.dto.TeamMatchReportUploadFormDTO;
import com.mvpiq.enums.UserRole;
import com.mvpiq.enums.NotificationType;
import com.mvpiq.service.notification.NotificationService;
import com.mvpiq.service.SupabaseStorageService;
import com.mvpiq.service.StorageDeletionOutboxService;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.resteasy.annotations.providers.multipart.MultipartForm;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;
import com.mvpiq.model.*;
import com.mvpiq.repositories.*;
import com.mvpiq.security.RoleBasedSecurityService;
import io.quarkus.security.Authenticated;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.time.OffsetDateTime;
import java.util.*;

@Path("/api/teams/{teamId}/matches/{matchId}/report")
@Authenticated
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class TeamMatchReportResource {
    @Inject TeamRepository teams;
    @Inject TeamMatchRepository matches;
    @Inject TeamMatchReportRepository reports;
    @Inject TeamMatchReportEventRepository reportEvents;
    @Inject TeamMembershipRepository teamMemberships;
    @Inject OrganizationMembershipRepository organizationMemberships;
    @Inject UserRepository users;
    @Inject RoleBasedSecurityService security;
    @Inject NotificationService notificationService;
    @Inject SupabaseStorageService storageService;
    @Inject StorageDeletionOutboxService storageDeletionOutboxService;
    @ConfigProperty(name = "supabase.bucket.match-reports", defaultValue = "match-reports")
    String matchReportsBucket = "match-reports";

    @GET @Transactional
    public Response get(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireMember(team, actorId);
        TeamMatch match = requireMatch(teamId, matchId);
        TeamMatchReport report = reports.find("teamMatch.id = ?1", matchId).firstResult();
        if (report == null) return Response.ok(Map.of("status", "NOT_CREATED", "matchId", matchId)).build();
        return Response.ok(view(report)).build();
    }

    @POST @Transactional
    public Response create(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId,
                           Map<String,Object> body) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireManager(team, actorId);
        TeamMatch match = requireMatch(teamId, matchId);
        if ("CANCELLED".equals(match.getStatus())) throw new BadRequestException("Cannot report a cancelled match");
        if (reports.find("teamMatch.id = ?1", matchId).firstResult() != null)
            throw new ClientErrorException("A match report already exists", Response.Status.CONFLICT);
        TeamMatchReport report = new TeamMatchReport();
        report.setTeamMatch(match); report.setTeam(team); report.setCreatedBy(users.findById(actorId));
        apply(report, body);
        reports.persist(report);
        recordEvent(report, actorId, "CREATED", "Referto creato in bozza");
        return Response.status(Response.Status.CREATED).entity(view(report)).build();
    }

    @PUT @Transactional
    public Response update(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId,
                           Map<String,Object> body) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireManager(team, actorId);
        TeamMatchReport report = requireReport(teamId, matchId);
        if (!"DRAFT".equals(report.getStatus()))
            throw new ClientErrorException("Only a draft report can be edited", Response.Status.CONFLICT);
        apply(report, body);
        recordEvent(report, actorId, "UPDATED", "Bozza aggiornata");
        return Response.ok(view(report)).build();
    }

    @POST @Path("/submit") @Transactional
    public Response submit(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId); requireManager(team, actorId);
        TeamMatchReport report = requireReport(teamId, matchId);
        if (!"DRAFT".equals(report.getStatus()))
            throw new ClientErrorException("Only a draft report can be submitted", Response.Status.CONFLICT);
        if (report.getHomeScore() == null || report.getAwayScore() == null)
            throw new BadRequestException("Final score is required before submission");
        report.setStatus("SUBMITTED"); report.setSubmittedBy(users.findById(actorId));
        report.setSubmittedAt(OffsetDateTime.now());
        recordEvent(report, actorId, "SUBMITTED", "Referto inviato per conferma");
        report.getTeamMatch().setStatus("COMPLETED");
        notifyReportRecipients(report, actorId, true, "Referto da confermare",
                "È stato inviato il referto della partita " + report.getTeamMatch().getOpponentName() + ".");
        return Response.ok(view(report)).build();
    }

    @POST @Path("/confirm") @Transactional
    public Response confirm(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId); requireOrganizationAdmin(team, actorId);
        TeamMatchReport report = requireReport(teamId, matchId);
        if (!"SUBMITTED".equals(report.getStatus()))
            throw new ClientErrorException("Only a submitted report can be confirmed", Response.Status.CONFLICT);
        report.setStatus("CONFIRMED"); report.setConfirmedBy(users.findById(actorId));
        report.setConfirmedAt(OffsetDateTime.now());
        recordEvent(report, actorId, "CONFIRMED", "Risultato confermato");
        notifyReportRecipients(report, actorId, false, "Risultato confermato",
                "Il risultato della partita " + report.getTeamMatch().getOpponentName() + " è stato confermato.");
        return Response.ok(view(report)).build();
    }


    @POST @Path("/attachment")
    @Consumes(MediaType.MULTIPART_FORM_DATA)
    @Produces(MediaType.APPLICATION_JSON)
    @Transactional
    public Response uploadAttachment(@PathParam("teamId") UUID teamId, @PathParam("matchId") UUID matchId,
                                     @MultipartForm TeamMatchReportUploadFormDTO form) {
        UUID actorId = requireUser();
        Team team = requireTeam(teamId);
        requireManager(team, actorId);
        TeamMatchReport report = requireReport(teamId, matchId);
        if (!"DRAFT".equals(report.getStatus())) {
            throw new ClientErrorException("Only a draft report can be updated", Response.Status.CONFLICT);
        }
        if (form == null || form.file == null || !form.file.isFile()) {
            throw new BadRequestException("Report attachment is required");
        }
        long size;
        try { size = Files.size(form.file.toPath()); }
        catch (IOException e) { throw new BadRequestException("Unable to read report attachment"); }
        if (size <= 0 || size > 10L * 1024L * 1024L) {
            throw new BadRequestException("Report attachment must be smaller than 10 MB");
        }
        String mime = form.contentType == null ? "" : form.contentType.trim().toLowerCase(Locale.ROOT);
        String extension;
        switch (mime) {
            case "application/pdf" -> { extension = "pdf"; if (!hasSignature(form.file, new byte[]{'%', 'P', 'D', 'F', '-'})) throw new BadRequestException("Invalid PDF file"); }
            case "image/jpeg", "image/jpg" -> { mime = "image/jpeg"; extension = "jpg"; if (!hasSignature(form.file, new byte[]{(byte)0xFF, (byte)0xD8, (byte)0xFF})) throw new BadRequestException("Invalid JPEG image"); }
            case "image/png" -> { extension = "png"; if (!hasSignature(form.file, new byte[]{(byte)0x89, 'P', 'N', 'G', 13, 10, 26, 10})) throw new BadRequestException("Invalid PNG image"); }
            default -> throw new BadRequestException("Only PDF, JPEG or PNG files are supported");
        }
        String originalName = form.originalFileName == null ? "referto." + extension : form.originalFileName;
        originalName = originalName.replace('\\', '/');
        originalName = originalName.substring(originalName.lastIndexOf('/') + 1).trim();
        if (originalName.isBlank()) originalName = "referto." + extension;
        if (originalName.length() > 255) originalName = originalName.substring(originalName.length() - 255);
        String path = "teams/" + teamId + "/matches/" + matchId + "/" + UUID.randomUUID() + "." + extension;
        storageService.uploadMatchReport(form.file, path, mime);
        String previousPath = report.getOfficialReportPath();
        report.setOfficialReportPath(path);
        report.setOfficialReportFileName(originalName);
        report.setOfficialReportMimeType(mime);
        report.setOfficialReportSizeBytes(size);
        report.setOfficialReportUrl(null);
        recordEvent(report, actorId, "UPDATED", "Allegato ufficiale caricato: " + originalName);
        if (previousPath != null && !previousPath.equals(path)) {
            // Persist cleanup intent in the same DB transaction as the pointer
            // update. A transient Storage outage must never silently orphan the
            // previous private report attachment.
            UUID ownerId = report.getCreatedBy() == null ? actorId : report.getCreatedBy().getId();
            UUID deletionKey = UUID.nameUUIDFromBytes(
                    (report.getId() + ":" + previousPath).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            storageDeletionOutboxService.enqueueObjectDeletion(
                    ownerId,
                    "TEAM_MATCH_REPORT_ATTACHMENT:" + deletionKey,
                    "TEAM_MATCH_REPORT_ATTACHMENT",
                    report.getId(),
                    matchReportsBucket,
                    previousPath);
        }
        return Response.ok(view(report)).build();
    }

    private boolean hasSignature(java.io.File file, byte[] signature) {
        try (var input = Files.newInputStream(file.toPath())) {
            for (byte expected : signature) if (input.read() != (expected & 0xFF)) return false;
            return true;
        } catch (IOException e) { return false; }
    }

    private void apply(TeamMatchReport report, Map<String,Object> body) {
        if (body == null) throw new BadRequestException("Request body is required");
        if (body.containsKey("homeScore")) report.setHomeScore(score(body.get("homeScore"), "homeScore"));
        if (body.containsKey("awayScore")) report.setAwayScore(score(body.get("awayScore"), "awayScore"));
        if ((report.getHomeScore() == null) != (report.getAwayScore() == null))
            throw new BadRequestException("Both homeScore and awayScore must be provided together");
        if (body.containsKey("periodScores")) {
            Object value = body.get("periodScores");
            if (!(value instanceof List<?> list)) throw new BadRequestException("periodScores must be an array");
            List<Map<String,Object>> periods = new ArrayList<>();
            for (Object item : list) {
                if (!(item instanceof Map<?,?> raw)) throw new BadRequestException("Each period score must be an object");
                int periodNumber = score(raw.get("period"), "period");
                int homePeriodScore = score(raw.get("homeScore"), "homeScore");
                int awayPeriodScore = score(raw.get("awayScore"), "awayScore");
                if (periodNumber < 1)
                    throw new BadRequestException("period must be a positive integer");
                Map<String,Object> row = new LinkedHashMap<>();
                row.put("period", periodNumber); row.put("homeScore", homePeriodScore);
                row.put("awayScore", awayPeriodScore); periods.add(row);
            }
            report.setPeriodScores(periods);
        }
        if (body.containsKey("statistics")) {
            Object value = body.get("statistics");
            if (!(value instanceof Map<?,?> raw)) throw new BadRequestException("statistics must be an object");
            Map<String,Object> stats = new LinkedHashMap<>();
            raw.forEach((k,v) -> { if (k instanceof String key) stats.put(key, v); });
            report.setStatistics(stats);
        }
        if (body.containsKey("notes")) report.setNotes(clean(body.get("notes")));
        if (body.containsKey("officialReportUrl")) {
            String url = clean(body.get("officialReportUrl"));
            if (url != null && !(url.startsWith("https://") || url.startsWith("http://")))
                throw new BadRequestException("officialReportUrl must be an HTTP(S) URL");
            if (url != null && url.length() > 1000) throw new BadRequestException("officialReportUrl is too long");
            report.setOfficialReportUrl(url);
        }
    }

    private Integer score(Object value, String field) {
        if (!(value instanceof Number n)) {
            throw new BadRequestException(field + " must be a non-negative integer");
        }
        double numeric = n.doubleValue();
        if (!Double.isFinite(numeric) || numeric < 0 || numeric > Integer.MAX_VALUE
                || numeric != Math.rint(numeric)) {
            throw new BadRequestException(field + " must be a non-negative integer");
        }
        return (int) numeric;
    }
    private String clean(Object value) { if (value == null) return null; String s=value.toString().trim(); return s.isEmpty()?null:s; }
    private UUID requireUser() { UUID id=security.getCurrentUserId(); if(id==null) throw new NotAuthorizedException("Authentication required"); return id; }
    private Team requireTeam(UUID id) {
        Team t=teams.findById(id);
        if(t==null || !"ACTIVE".equals(t.getStatus()) || t.getOrganization()==null || !"ACTIVE".equals(t.getOrganization().getStatus()))
            throw new NotFoundException("Team not found");
        return t;
    }
    private TeamMatch requireMatch(UUID teamId, UUID matchId) {
        TeamMatch m=matches.find("id = ?1 and team.id = ?2 and deletedAt is null",matchId,teamId).firstResult();
        if(m==null) throw new NotFoundException("Team match not found"); return m;
    }
    private TeamMatchReport requireReport(UUID teamId, UUID matchId) {
        TeamMatchReport r=reports.find("teamMatch.id = ?1 and team.id = ?2",matchId,teamId).firstResult();
        if(r==null) throw new NotFoundException("Match report not found"); return r;
    }
    private void requireMember(Team t, UUID userId) {
        if(security.hasRole(UserRole.ADMIN)) return;
        TeamMembership tm=teamMemberships.find("team.id = ?1 and user.id = ?2 and status = 'ACTIVE'",t.getId(),userId).firstResult();
        if(tm!=null && current(tm.getStartsAt(),tm.getEndsAt())) return;
        OrganizationMembership om=organizationMemberships.find("organization.id = ?1 and user.id = ?2 and status = 'ACTIVE'",t.getOrganization().getId(),userId).firstResult();
        if(om!=null && current(om.getStartsAt(),om.getEndsAt()) && Set.of("OWNER","ADMIN").contains(om.getMembershipRole())) return;
        throw new ForbiddenException("Active team membership required");
    }
    private void requireManager(Team t, UUID userId) {
        if(security.hasRole(UserRole.ADMIN)) return;
        OrganizationMembership om=organizationMemberships.find("organization.id = ?1 and user.id = ?2 and status = 'ACTIVE'",t.getOrganization().getId(),userId).firstResult();
        if(om!=null && current(om.getStartsAt(),om.getEndsAt()) && Set.of("OWNER","ADMIN").contains(om.getMembershipRole())) return;
        TeamMembership tm=teamMemberships.find("team.id = ?1 and user.id = ?2 and status = 'ACTIVE'",t.getId(),userId).firstResult();
        if(tm!=null && current(tm.getStartsAt(),tm.getEndsAt()) && "TRAINER".equals(tm.getMembershipRole())) return;
        throw new ForbiddenException("Team manager or trainer required");
    }
    private void requireOrganizationAdmin(Team t, UUID userId) {
        if(security.hasRole(UserRole.ADMIN)) return;
        OrganizationMembership om=organizationMemberships.find("organization.id = ?1 and user.id = ?2 and status = 'ACTIVE'",t.getOrganization().getId(),userId).firstResult();
        if(om==null || !current(om.getStartsAt(),om.getEndsAt()) || !Set.of("OWNER","ADMIN").contains(om.getMembershipRole()))
            throw new ForbiddenException("Organization owner or administrator required to confirm");
    }
    private boolean current(OffsetDateTime start, OffsetDateTime end) {
        OffsetDateTime now=OffsetDateTime.now(); return (start==null || !start.isAfter(now)) && (end==null || !end.isBefore(now));
    }
    private void notifyReportRecipients(TeamMatchReport report, UUID actorId, boolean managersOnly,
                                        String title, String message) {
        Set<UUID> recipients = new LinkedHashSet<>();
        if (managersOnly) {
            organizationMemberships.find("organization.id = ?1 and status = 'ACTIVE'",
                    report.getTeam().getOrganization().getId()).list().stream()
                    .filter(m -> current(m.getStartsAt(), m.getEndsAt()))
                    .filter(m -> Set.of("OWNER", "ADMIN").contains(m.getMembershipRole()))
                    .map(m -> m.getUser().getId()).forEach(recipients::add);
            teamMemberships.find("team.id = ?1 and status = 'ACTIVE'", report.getTeam().getId()).list().stream()
                    .filter(m -> current(m.getStartsAt(), m.getEndsAt()))
                    .filter(m -> "TRAINER".equals(m.getMembershipRole()))
                    .map(m -> m.getUser().getId()).forEach(recipients::add);
        } else {
            teamMemberships.find("team.id = ?1 and status = 'ACTIVE'", report.getTeam().getId()).list().stream()
                    .filter(m -> current(m.getStartsAt(), m.getEndsAt()))
                    .map(m -> m.getUser().getId()).forEach(recipients::add);
            organizationMemberships.find("organization.id = ?1 and status = 'ACTIVE'",
                    report.getTeam().getOrganization().getId()).list().stream()
                    .filter(m -> current(m.getStartsAt(), m.getEndsAt()))
                    .filter(m -> Set.of("OWNER", "ADMIN").contains(m.getMembershipRole()))
                    .map(m -> m.getUser().getId()).forEach(recipients::add);
        }
        recipients.remove(actorId);
        Map<String,String> data = Map.of(
                "type", "TEAM_MATCH_REPORT",
                "action", "OPEN_TEAM_MATCH_REPORT",
                "teamId", report.getTeam().getId().toString(),
                "matchId", report.getTeamMatch().getId().toString(),
                "reportId", report.getId().toString());
        recipients.forEach(userId -> notificationService.createNotificationWithoutPush(
                userId, title, message, NotificationType.TEAM_MATCH_REPORT, data));
    }

    private void recordEvent(TeamMatchReport report, UUID actorId, String eventType, String details) {
        reportEvents.persist(TeamMatchReportEvent.builder()
                .report(report).actor(users.findById(actorId))
                .eventType(eventType).details(details).createdAt(OffsetDateTime.now()).build());
    }

    private Map<String,Object> view(TeamMatchReport r) {
        Map<String,Object> v=new LinkedHashMap<>();
        v.put("id",r.getId()); v.put("teamId",r.getTeam().getId()); v.put("matchId",r.getTeamMatch().getId());
        v.put("status",r.getStatus()); v.put("homeScore",r.getHomeScore()); v.put("awayScore",r.getAwayScore());
        v.put("periodScores",r.getPeriodScores()); v.put("statistics",r.getStatistics()); v.put("notes",r.getNotes());
        v.put("officialReportUrl", r.getOfficialReportPath() != null
                ? storageService.createSignedMatchReportUrl(r.getOfficialReportPath(), 60)
                : r.getOfficialReportUrl());
        v.put("officialReportFileName", r.getOfficialReportFileName());
        v.put("officialReportMimeType", r.getOfficialReportMimeType());
        v.put("officialReportSizeBytes", r.getOfficialReportSizeBytes());
        v.put("submittedAt",r.getSubmittedAt());
        v.put("confirmedAt",r.getConfirmedAt()); v.put("createdAt",r.getCreatedAt()); v.put("updatedAt",r.getUpdatedAt());
        v.put("history", reportEvents.findByReport(r.getId()).stream().map(e -> {
            Map<String,Object> event = new LinkedHashMap<>();
            event.put("eventType", e.getEventType()); event.put("details", e.getDetails());
            event.put("actorName", e.getActor() == null ? null : e.getActor().getDisplayName());
            event.put("createdAt", e.getCreatedAt()); return event;
        }).toList());
        return v;
    }
}