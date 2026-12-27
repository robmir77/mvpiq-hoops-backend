package com.mvpiq.service;

import com.mvpiq.dto.*;
import com.mvpiq.model.*;
import com.mvpiq.repositories.*;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.NoResultException;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.time.OffsetDateTime;
import java.net.URI;
import java.time.Year;
import java.util.*;

@ApplicationScoped
@Transactional
public class PlayerCvService {

    @Inject EntityManager entityManager;
    @Inject PlayerRepository playerRepository;
    @Inject PlayerCvRepository cvRepository;
    @Inject PlayerCvTeamRepository teamRepository;
    @Inject PlayerCvHighlightRepository highlightRepository;
    @Inject PositionMetadataRepository positionRepository;
    @Inject MediaAssetRepository mediaAssetRepository;
    @Inject MediaPublicationConsentService publicationConsentService;
    @Inject SupabaseStorageService storageService;

    @ConfigProperty(name = "supabase.bucket.private-videos", defaultValue = "private-videos")
    String privateVideosBucket = "private-videos";

    @ConfigProperty(name = "app.public.base-url", defaultValue = "__DISABLED__")
    String publicBaseUrl;

    // Share links are permanent until the player revokes them; a positive value
    // can opt an installation into an explicit expiry policy.
    @ConfigProperty(name = "app.public.cv-token-validity-days", defaultValue = "0")
    int cvTokenValidityDays;

    // ─── ACCESS POLICY ────────────────────────────────────────
    public boolean isSharingEnabled(UUID playerId) {
        return cvRepository.findByPlayerIdNativeQuery(playerId)
                .map(cv -> Boolean.TRUE.equals(cv.getShareEnabled()))
                .orElse(false);
    }

    // ─── GET CV ───────────────────────────────────────────────
    public PlayerCvDTO getCv(UUID playerId) {
        return getCv(playerId, false);
    }

    public PlayerCvDTO getCv(UUID playerId, boolean ownerView) {
        PlayerCv cv = cvRepository.findByPlayerIdNativeQuery(playerId).orElse(null);
        if (cv == null) {
            requirePlayer(playerId);
            PlayerCvDTO empty = new PlayerCvDTO();
            empty.setTeams(List.of());
            empty.setHighlights(List.of());
            empty.setSharing(CvSharingDTO.builder().shareEnabled(false).build());
            return empty;
        }
        List<PlayerCvTeam> teams = teamRepository.findByPlayerIdColumn(playerId);
        List<PlayerCvHighlight> highlights = highlightRepository.findByCvId(cv.getId());
        return toDTO(cv, teams, highlights, ownerView);
    }

    // ─── UPDATE CV ────────────────────────────────────────────
    public PlayerCvDTO updateCv(UUID playerId, PlayerCvDTO dto) {
        Player player = requirePlayer(playerId);
        PlayerCv cv = cvRepository.findByPlayerIdNativeQuery(playerId)
                .orElseGet(() -> {
                    PlayerCv newCv = new PlayerCv();
                    newCv.setPlayer(player);
                    cvRepository.persist(newCv);
                    return newCv;
                });

        cv.setHeadline(dto.getHeadline());
        cv.setSummary(dto.getSummary());
        cv.setStats(dto.getStats());
        cv.setUpdatedAt(OffsetDateTime.now());

        // Rebuild teams
        teamRepository.delete("cv.id", cv.getId());
        if (dto.getTeams() != null) {
            for (PlayerCvTeamDTO teamDto : dto.getTeams()) {
                validateTeamYears(teamDto);
                PlayerCvTeam team = new PlayerCvTeam();
                team.setCv(cv);
                team.setTeamName(teamDto.getTeamName());
                team.setCategoryId(teamDto.getCategoryId());
                team.setStartYear(teamDto.getStartYear());
                team.setEndYear(teamDto.getEndYear());
                team.setNotes(teamDto.getNotes());
                if (teamDto.getPositionId() != null) {
                    PositionMetadata pos = positionRepository
                            .find("id = ?1 and isActive = true", teamDto.getPositionId())
                            .firstResultOptional()
                            .orElseThrow(() -> new NotFoundException("Active position not found"));
                    team.setPosition(pos);
                }
                teamRepository.persist(team);
            }
        }

        return getCv(playerId, true);
    }

    // ─── ENABLE SHARE ─────────────────────────────────────────
    public CvSharingDTO enableSharing(UUID playerId) {
        Player player = requireActivePlayerForShareChange(playerId);
        if (!hasConfiguredPublicBaseUrl()) {
            throw new BadRequestException("Public CV base URL is not configured");
        }
        PlayerCv cv = cvRepository.findByPlayerIdNativeQuery(playerId).orElseGet(() -> {
            PlayerCv newCv = new PlayerCv();
            newCv.setPlayer(player);
            cvRepository.persist(newCv);
            return newCv;
        });
        // Each activation creates a new capability token; previously shared URLs stay invalid.
        cv.setShareToken(UUID.randomUUID());
        cv.setShareEnabled(true);
        cv.setPublicUpdatedAt(OffsetDateTime.now());
        return buildSharingDTO(cv);
    }

    // ─── DISABLE SHARE ────────────────────────────────────────
    public CvSharingDTO disableSharing(UUID playerId) {
        PlayerCv cv = findOrCreateCvForShareChange(playerId);
        cv.setShareEnabled(false);
        // Rotate on revocation as well, invalidating every previously distributed URL.
        cv.setShareToken(UUID.randomUUID());
        cv.setPublicUpdatedAt(OffsetDateTime.now());
        return buildSharingDTO(cv);
    }

    // ─── GET HIGHLIGHTS ───────────────────────────────────────
    public List<PlayerCvHighlightDTO> getHighlights(UUID playerId) {
        return getHighlights(playerId, false);
    }

    public List<PlayerCvHighlightDTO> getHighlights(UUID playerId, boolean ownerView) {
        PlayerCv cv = cvRepository.findByPlayerIdNativeQuery(playerId).orElse(null);
        if (cv == null) {
            requirePlayer(playerId);
            return List.of();
        }
        return highlightRepository.findByCvId(cv.getId()).stream()
                .map(highlight -> toHighlightDTO(highlight, ownerView))
                .filter(Objects::nonNull).toList();
    }

    // ─── ADD HIGHLIGHT (link esterno o mediaId esistente) ─────
    public PlayerCvHighlightDTO addHighlight(UUID playerId, AddHighlightRequest req) {
        PlayerCv cv = findOrCreateCv(playerId);

        if (req.getTitle() == null || req.getTitle().isBlank()) {
            throw new BadRequestException("title is required");
        }

        MediaAsset media;

        if (req.getExternalUrl() != null && !req.getExternalUrl().isBlank()) {
            // Link esterno: crea un MediaAsset con solo externalUrl
            String externalUrl = validateExternalUrl(req.getExternalUrl());
            media = MediaAsset.builder()
                    .id(UUID.randomUUID())
                    .ownerId(playerId)
                    .title(req.getTitle())
                    .description(req.getDescription())
                    .mediaType("highlight")
                    .storageUrl(externalUrl)
                    .externalUrl(externalUrl)
                    .visibility("PRIVATE")
                    .build();
            mediaAssetRepository.persist(media);

        } else if (req.getMediaId() != null && !req.getMediaId().isBlank()) {
            // MediaAsset già esistente
            UUID mediaId;
            try {
                mediaId = UUID.fromString(req.getMediaId());
            } catch (IllegalArgumentException e) {
                throw new BadRequestException("mediaId is invalid");
            }
            media = mediaAssetRepository.findByIdOptional(mediaId)
                    .orElseThrow(() -> new NotFoundException("MediaAsset not found"));
            if (media.getOwnerId() == null || !playerId.equals(media.getOwnerId())) {
                throw new ForbiddenException("A CV can only include media owned by its athlete");
            }
        } else {
            throw new BadRequestException("Either externalUrl or mediaId is required");
        }

        PlayerCvHighlight highlight = PlayerCvHighlight.builder()
                .id(UUID.randomUUID())
                .cv(cv)
                .media(media)
                .title(req.getTitle())
                .description(req.getDescription())
                .createdAt(OffsetDateTime.now())
                .build();

        highlightRepository.persist(highlight);
        return toHighlightDTO(highlight, true);
    }

    // ─── DELETE HIGHLIGHT ─────────────────────────────────────
    public void deleteHighlight(UUID playerId, UUID highlightId) {
        PlayerCv cv = findOrCreateCv(playerId);
        PlayerCvHighlight highlight = highlightRepository.findByIdOptional(highlightId)
                .orElseThrow(() -> new NotFoundException("Highlight not found"));

        // Verifica che l'highlight appartenga a questo CV
        if (!highlight.getCv().getId().equals(cv.getId())) {
            throw new BadRequestException("Highlight does not belong to this player's CV");
        }

        highlightRepository.delete(highlight);
    }

    // ─── GET PUBLIC CV (senza auth, via shareToken) ───────────
    public PlayerCvDTO getPublicCv(UUID shareToken) {
        PlayerCv cv = cvRepository.findByShareTokenAndEnabled(shareToken)
                .orElseThrow(() -> new NotFoundException("CV not found or not public"));
        User sharedPlayer = cv.getPlayer();
        if (sharedPlayer == null || !"ACTIVE".equalsIgnoreCase(sharedPlayer.getStatus())
                || sharedPlayer.getDeletedAt() != null) {
            throw new NotFoundException("CV not found or not public");
        }
        OffsetDateTime issuedAt = cv.getPublicUpdatedAt();
        if (cvTokenValidityDays > 0
                && (issuedAt == null || issuedAt.isBefore(OffsetDateTime.now().minusDays(cvTokenValidityDays)))) {
            throw new NotFoundException("CV sharing link has expired");
        }

        List<PlayerCvTeam>      teams      = teamRepository.findByPlayerIdColumn(cv.getPlayer().getId());
        List<PlayerCvHighlight> highlights = highlightRepository.findByCvId(cv.getId());
        return toDTO(cv, teams, highlights, false);
    }

    // ─── HTML PUBBLICO ────────────────────────────────────────
    public String getPublicCvHtml(UUID shareToken) {
        PlayerCvDTO cv = getPublicCv(shareToken);
        return buildHtml(cv, shareToken);
    }

    // ─── HELPER PRIVATI ───────────────────────────────────────

    private PlayerCv findOrCreateCvForShareChange(UUID playerId) {
        Player player = requireActivePlayerForShareChange(playerId);
        return cvRepository.findByPlayerIdNativeQuery(playerId).orElseGet(() -> {
            PlayerCv newCv = new PlayerCv();
            newCv.setPlayer(player);
            cvRepository.persist(newCv);
            return newCv;
        });
    }

    private Player requireActivePlayerForShareChange(UUID playerId) {
        if (playerId == null) throw new BadRequestException("Player is required");
        // Account erasure locks users before disabling the CV share capability.
        // Taking the same lock prevents a concurrent enable operation from
        // restoring a public token after erasure has revoked it.
        try {
            entityManager.createNativeQuery(
                    "SELECT id FROM users WHERE id = :playerId AND status = 'ACTIVE' AND deleted_at IS NULL FOR UPDATE")
                    .setParameter("playerId", playerId).getSingleResult();
        } catch (NoResultException missingOrInactive) {
            throw new NotFoundException("Active player not found");
        }
        Player player = requirePlayer(playerId);
        if (!"ACTIVE".equalsIgnoreCase(player.getStatus()) || player.getDeletedAt() != null) {
            throw new NotFoundException("Active player not found");
        }
        return player;
    }

    private boolean hasConfiguredPublicBaseUrl() {
        return publicBaseUrl != null && !publicBaseUrl.isBlank()
                && !"__DISABLED__".equalsIgnoreCase(publicBaseUrl.trim());
    }

    private PlayerCv findOrCreateCv(UUID playerId) {
        return cvRepository.findByPlayerIdNativeQuery(playerId).orElseGet(() -> {
            Player player = requirePlayer(playerId);
            PlayerCv newCv = new PlayerCv();
            newCv.setPlayer(player);
            cvRepository.persist(newCv);
            return newCv;
        });
    }

    private Player requirePlayer(UUID playerId) {
        return playerRepository.findByIdOptional(playerId)
                .orElseThrow(() -> new NotFoundException("Player not found: " + playerId));
    }

    private CvSharingDTO buildSharingDTO(PlayerCv cv) {
        // Boolean wrapper può essere null su righe pre-migration: usiamo Boolean.TRUE.equals()
        boolean enabled = Boolean.TRUE.equals(cv.getShareEnabled());
        UUID token = cv.getShareToken();
        return CvSharingDTO.builder()
                .shareToken(token != null ? token.toString() : null)
                .shareEnabled(enabled)
                .publicUrl(enabled && token != null && hasConfiguredPublicBaseUrl()
                        ? publicBaseUrl.trim().replaceAll("/+$", "") + "/public/cv/" + token + "/view"
                        : null)
                .build();
    }

    private PlayerCvDTO toDTO(PlayerCv cv, List<PlayerCvTeam> teams, List<PlayerCvHighlight> highlights,
                              boolean ownerView) {
        PlayerCvDTO dto = new PlayerCvDTO();
        dto.setPlayerName(cv.getPlayer() != null && cv.getPlayer().getDisplayName() != null
                && !cv.getPlayer().getDisplayName().isBlank() ? cv.getPlayer().getDisplayName() : "Atleta");
        dto.setHeadline(cv.getHeadline());
        dto.setSummary(cv.getSummary());
        dto.setStats(cv.getStats());
        dto.setSharing(buildSharingDTO(cv));

        dto.setTeams(teams.stream().map(t -> {
            PlayerCvTeamDTO td = new PlayerCvTeamDTO();
            td.setId(t.getId());
            td.setTeamName(t.getTeamName());
            td.setCategoryId(t.getCategoryId());
            td.setStartYear(t.getStartYear());
            td.setEndYear(t.getEndYear());
            td.setNotes(t.getNotes());
            if (t.getPosition() != null) td.setPositionId(t.getPosition().getId());
            return td;
        }).toList());

        dto.setHighlights(highlights.stream()
                .map(highlight -> toHighlightDTO(highlight, ownerView))
                .filter(Objects::nonNull).toList());

        return dto;
    }

    private PlayerCvHighlightDTO toHighlightDTO(PlayerCvHighlight highlight, boolean ownerView) {
        String externalUrl = safeHttpUrl(highlight.getExternalUrl());
        String storageUrl = null;
        String thumbnailUrl = null;
        UUID mediaId = null;
        boolean allowStorageThumbnail = ownerView;

        MediaAsset media = highlight.getMedia();
        if (media != null) {
            mediaId = media.getId();
            String mediaExternalUrl = safeHttpUrl(media.getExternalUrl());
            if (mediaExternalUrl != null) {
                boolean consentedPublic = "PUBLIC".equalsIgnoreCase(media.getVisibility())
                        && publicationConsentService != null
                        && publicationConsentService.hasActiveConsent(media);
                if (!ownerView && !consentedPublic) return null;
                externalUrl = mediaExternalUrl;
                allowStorageThumbnail = ownerView || consentedPublic;
            } else if ("SUPABASE".equalsIgnoreCase(media.getStorageProvider())) {
                boolean consentedPublic = "PUBLIC".equalsIgnoreCase(media.getVisibility())
                        && publicationConsentService != null
                        && publicationConsentService.hasActiveConsent(media);
                boolean allowed = ownerView || consentedPublic;
                if (!allowed) return null;
                allowStorageThumbnail = true;
                if (privateVideosBucket.equals(media.getStorageBucket())
                        && media.getStoragePath() != null && !media.getStoragePath().isBlank()) {
                    storageUrl = storageService.createSignedVideoUrl(
                            media.getStoragePath(), 60, privateVideosBucket);
                } else if (!ownerView) {
                    // Public CVs and professional readers never receive legacy/unmapped Storage URLs.
                    return null;
                }
            } else {
                boolean consentedPublic = "PUBLIC".equalsIgnoreCase(media.getVisibility())
                        && publicationConsentService != null
                        && publicationConsentService.hasActiveConsent(media);
                boolean allowed = ownerView || consentedPublic;
                if (!allowed) return null;
                allowStorageThumbnail = allowed;
                String candidateStorageUrl = media.getStorageUrl();
                if (candidateStorageUrl != null && storageService != null) {
                    var location = storageService.parseStorageObjectLocation(candidateStorageUrl);
                    if (location.isPresent()) {
                        storageUrl = storageService.createSignedVideoUrl(
                                location.get().objectPath(), 60, location.get().bucket());
                    } else if (!candidateStorageUrl.toLowerCase(java.util.Locale.ROOT).contains("/storage/v1/object/")) {
                        externalUrl = safeHttpUrl(candidateStorageUrl);
                    }
                } else if (candidateStorageUrl != null
                        && !candidateStorageUrl.toLowerCase(java.util.Locale.ROOT).contains("/storage/v1/object/")) {
                    externalUrl = safeHttpUrl(candidateStorageUrl);
                }
            }
        }

        if (highlight.getThumbnailUrl() != null && !highlight.getThumbnailUrl().isBlank()) {
            thumbnailUrl = resolveHighlightThumbnail(highlight.getThumbnailUrl(), allowStorageThumbnail);
        }
        if (thumbnailUrl == null && media != null && media.getThumbnailUrl() != null
                && !media.getThumbnailUrl().isBlank()) {
            thumbnailUrl = resolveHighlightThumbnail(media.getThumbnailUrl(), allowStorageThumbnail);
        }

        if (!ownerView && media != null && externalUrl == null && storageUrl == null) return null;
        return PlayerCvHighlightDTO.builder()
                .id(highlight.getId())
                .title(highlight.getTitle())
                .description(highlight.getDescription())
                .externalUrl(externalUrl)
                .storageUrl(storageUrl)
                .thumbnailUrl(thumbnailUrl)
                .mediaId(mediaId)
                .build();
    }

    private String resolveHighlightThumbnail(String value, boolean allowStorage) {
        if (value == null || value.isBlank()) return null;
        if (storageService != null) {
            var location = storageService.parseStorageObjectLocation(value);
            if (location.isPresent()) {
                return allowStorage ? storageService.createSignedVideoUrl(
                        location.get().objectPath(), 60, location.get().bucket()) : null;
            }
        }
        if (value.toLowerCase(java.util.Locale.ROOT).contains("/storage/v1/object/")) return null;
        return safeHttpUrl(value);
    }

    private void validateTeamYears(PlayerCvTeamDTO dto) {
        Integer start = dto.getStartYear();
        Integer end   = dto.getEndYear();
        int currentYear = Year.now().getValue();

        if (start == null) throw new BadRequestException("Start year is required");
        if (start < 1900 || start > currentYear) throw new BadRequestException("Start year is not valid");
        if (end != null) {
            if (end < start) throw new BadRequestException("End year cannot be before start year");
            if (end > currentYear) throw new BadRequestException("End year cannot be in the future");
        }
    }

    // ─── HTML GENERATOR ───────────────────────────────────────
    private String buildHtml(PlayerCvDTO cv, UUID shareToken) {
        StringBuilder stats = new StringBuilder();
        if (cv.getStats() != null) {
            cv.getStats().entrySet().stream()
                    .filter(entry -> entry.getKey() != null && entry.getValue() != null)
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(entry -> stats.append("<div class='stat-card'>")
                            .append("<div class='stat-label'>").append(esc(entry.getKey())).append("</div>")
                            .append("<div class='stat-value'>").append(esc(String.valueOf(entry.getValue()))).append("</div>")
                            .append("</div>"));
        }
        String statsSection = stats.isEmpty() ? ""
                : "<div class='section'><div class='section-title'>Statistiche</div><div class='stats-grid'>"
                + stats + "</div></div>";

        StringBuilder teams = new StringBuilder();
        if (cv.getTeams() != null) {
            for (var t : cv.getTeams()) {
                teams.append("<div class='card'>")
                     .append("<div class='card-title'>").append(esc(t.getTeamName())).append("</div>")
                     .append("<div class='card-meta'>Categoria: ").append(t.getCategoryId()).append("</div>");
                if (t.getStartYear() != null) teams.append("<div class='card-meta'>").append(t.getStartYear())
                        .append(t.getEndYear() != null ? " – " + t.getEndYear() : " – in corso").append("</div>");
                if (t.getNotes() != null) teams.append("<div class='card-note'>").append(esc(t.getNotes())).append("</div>");
                teams.append("</div>");
            }
        }
        if (teams.isEmpty()) teams.append("<p class='empty'>Nessuna squadra registrata</p>");

        StringBuilder highlights = new StringBuilder();
        if (cv.getHighlights() != null) {
            for (var h : cv.getHighlights()) {
                String candidateUrl = h.getExternalUrl() != null ? h.getExternalUrl() : h.getStorageUrl();
                String url = safeHttpUrl(candidateUrl);
                highlights.append("<div class='card highlight-card'>")
                          .append("<div class='card-title'>").append(esc(h.getTitle())).append("</div>");
                if (h.getDescription() != null) highlights.append("<div class='card-note'>").append(esc(h.getDescription())).append("</div>");
                if (url != null) highlights.append("<a class='hl-link' href='").append(esc(url)).append("' target='_blank' rel='noopener noreferrer'>▶ Guarda video</a>");
                highlights.append("</div>");
            }
        }
        if (highlights.isEmpty()) highlights.append("<p class='empty'>Nessun highlight aggiunto</p>");

        return """
<!DOCTYPE html>
<html lang="it">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>CV Sportivo – MVPiQ Hoops</title>
<style>
  :root { --orange: #ff8c00; --bg: #0b0f1a; --card: #1e2433; --border: #2a2a2a; --text: #fff; --muted: #aaa; }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body { background: var(--bg); color: var(--text); font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif; min-height: 100vh; }
  .header { background: linear-gradient(135deg, #0b0f1a 0%%, #1a2035 100%%); padding: 40px 24px 32px; border-bottom: 2px solid var(--orange); }
  .badge { display: inline-block; background: var(--orange); color: #fff; font-size: 11px; font-weight: 700; letter-spacing: 1px; padding: 4px 10px; border-radius: 20px; margin-bottom: 12px; text-transform: uppercase; }
  .player-name { color: var(--muted); font-size: 15px; font-weight: 600; margin-bottom: 6px; }
  .headline { font-size: clamp(20px, 4vw, 28px); font-weight: 800; color: var(--text); margin-bottom: 8px; }
  .summary { color: var(--muted); font-size: 15px; line-height: 1.6; max-width: 680px; }
  .container { max-width: 760px; margin: 0 auto; padding: 32px 24px; }
  .section { margin-bottom: 36px; }
  .section-title { font-size: 13px; font-weight: 700; color: var(--orange); text-transform: uppercase; letter-spacing: 1.5px; margin-bottom: 16px; display: flex; align-items: center; gap: 8px; }
  .section-title::after { content: ''; flex: 1; height: 1px; background: var(--border); }
  .card { background: var(--card); border: 1px solid var(--border); border-radius: 12px; padding: 16px 18px; margin-bottom: 10px; }
  .highlight-card { border-left: 3px solid var(--orange); }
  .card-title { font-size: 15px; font-weight: 700; color: var(--text); margin-bottom: 4px; }
  .card-meta { font-size: 13px; color: var(--muted); margin-bottom: 2px; }
  .card-note { font-size: 13px; color: #888; margin-top: 6px; }
  .stats-grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(130px, 1fr)); gap: 10px; }
  .stat-card { background: var(--card); border: 1px solid var(--border); border-radius: 12px; padding: 14px; }
  .stat-label { color: var(--muted); font-size: 12px; margin-bottom: 5px; }
  .stat-value { color: var(--text); font-size: 20px; font-weight: 800; overflow-wrap: anywhere; }
  .hl-link { display: inline-block; margin-top: 10px; background: var(--orange); color: #fff; text-decoration: none; padding: 6px 14px; border-radius: 20px; font-size: 13px; font-weight: 600; }
  .hl-link:hover { opacity: 0.85; }
  .empty { color: #555; font-style: italic; font-size: 14px; }
  .footer { text-align: center; padding: 32px 24px; border-top: 1px solid var(--border); color: #444; font-size: 12px; }
  .footer a { color: var(--orange); text-decoration: none; }
</style>
</head>
<body>
<div class="header">
  <div style="max-width:760px;margin:0 auto">
    <div class="badge">🏀 MVPiQ Hoops</div>
    <div class="player-name">%s</div>
    <div class="headline">%s</div>
    %s
  </div>
</div>
<div class="container">
  %s
  <div class="section">
    <div class="section-title">Carriera</div>
    %s
  </div>
  <div class="section">
    <div class="section-title">Highlights Video</div>
    %s
  </div>
</div>
<div class="footer">
  CV generato con <a href="https://mvpiq-hoops.com">MVPiQ Hoops</a> · %s
</div>
</body>
</html>
""".formatted(
                esc(cv.getPlayerName()),
                esc(cv.getHeadline() != null ? cv.getHeadline() : "CV Sportivo"),
                cv.getSummary() != null ? "<div class='summary'>" + esc(cv.getSummary()) + "</div>" : "",
                statsSection,
                teams,
                highlights,
                java.time.LocalDate.now().toString()
        );
    }

    private String validateExternalUrl(String value) {
        String safe = safeHttpUrl(value);
        if (safe == null) throw new BadRequestException("externalUrl must be a valid HTTP or HTTPS URL");
        return safe;
    }

    private String safeHttpUrl(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme();
            if (uri.getHost() == null || uri.getUserInfo() != null
                    || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
                return null;
            }
            return uri.toASCIIString();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
