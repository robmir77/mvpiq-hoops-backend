package com.mvpiq.service;

import com.mvpiq.model.ScoutSavedFilter;
import com.mvpiq.model.User;
import com.mvpiq.repositories.ScoutSavedFilterRepository;
import com.mvpiq.repositories.UserRepository;
import com.mvpiq.repositories.PlayerRepository;
import com.mvpiq.repositories.PlayerCvRepository;\nimport com.mvpiq.repositories.RankingRepository;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import com.mvpiq.model.Player;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import lombok.extern.slf4j.Slf4j;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@ApplicationScoped
public class ScoutService {

    @Inject
    ScoutSavedFilterRepository scoutSavedFilterRepository;


    @Inject
    UserRepository userRepository;

    @Inject
    PlayerRepository playerRepository;

    @Inject
    PlayerCvRepository playerCvRepository;

    @Inject
    RankingRepository rankingRepository;

    @ConfigProperty(name = "app.public.base-url", defaultValue = "https://app.mvpiq-hoops.com")
    String publicBaseUrl;

    @ConfigProperty(name = "app.public.cv-token-validity-days", defaultValue = "30")
    int cvTokenValidityDays;

    @Transactional
    public ScoutSavedFilter createSavedFilter(UUID scoutId, String name, Map<String, Object> filterJson) {
        log.info("Creating saved filter '{}' for scout: {}", name, scoutId);
        
        Optional<User> scout = userRepository.findByIdOptional(scoutId);
        if (scout.isEmpty()) {
            throw new IllegalArgumentException("Scout not found: " + scoutId);
        }
        
        ScoutSavedFilter filter = new ScoutSavedFilter();
        filter.setScout(scout.get());
        filter.setName(name);
        filter.setFilterJson(filterJson);
        filter.setCreatedAt(OffsetDateTime.now());
        filter.setUpdatedAt(OffsetDateTime.now());
        
        scoutSavedFilterRepository.persist(filter);
        log.info("Saved filter created with ID: {}", filter.getId());
        return filter;
    }

    @Transactional
    public ScoutSavedFilter updateSavedFilter(UUID filterId, UUID scoutId, String name, Map<String, Object> filterJson) {
        log.info("Updating saved filter: {}", filterId);

        Optional<ScoutSavedFilter> existingFilter = scoutSavedFilterRepository.findByIdOptional(filterId);
        if (existingFilter.isEmpty() || existingFilter.get().getScout() == null
                || !scoutId.equals(existingFilter.get().getScout().getId())) {
            throw new jakarta.ws.rs.NotFoundException("Saved filter not found");
        }

        ScoutSavedFilter filter = existingFilter.get();
        filter.setName(name);
        filter.setFilterJson(filterJson);
        filter.setUpdatedAt(OffsetDateTime.now());
        
        scoutSavedFilterRepository.persist(filter);
        log.info("Saved filter updated: {}", filterId);
        return filter;
    }

    @Transactional
    public void deleteSavedFilter(UUID filterId, UUID scoutId) {
        log.info("Deleting saved filter: {}", filterId);

        ScoutSavedFilter filter = scoutSavedFilterRepository.findById(filterId);
        if (filter == null || filter.getScout() == null || !scoutId.equals(filter.getScout().getId())) {
            throw new jakarta.ws.rs.NotFoundException("Saved filter not found");
        }
        scoutSavedFilterRepository.delete(filter);
        log.info("Saved filter deleted: {}", filterId);
    }

    public List<ScoutSavedFilter> getScoutSavedFilters(UUID scoutId) {
        return scoutSavedFilterRepository.findByScoutId(scoutId);
    }

    public Optional<ScoutSavedFilter> getSavedFilter(UUID filterId, UUID scoutId) {
        ScoutSavedFilter filter = scoutSavedFilterRepository.findById(filterId);
        if (filter == null || filter.getScout() == null || !scoutId.equals(filter.getScout().getId())) {
            return Optional.empty();
        }
        return Optional.of(filter);
    }

    public List<ScoutSavedFilter> searchSavedFilters(UUID scoutId, String name) {
        return scoutSavedFilterRepository.findByNameContaining(scoutId, name);
    }

    /** Search only player profiles whose owners explicitly enabled public visibility. */
    @Transactional
    public List<Map<String, Object>> searchPlayers(Map<String, Object> filters) {
        Map<String, Object> safeFilters = filters == null ? Map.of() : filters;
        String term = readFilter(safeFilters, "query", 80);
        String level = readFilter(safeFilters, "level", 50);
        String position = readFilter(safeFilters, "position", 20);
        int limit = 30;
        Object requestedLimit = safeFilters.get("limit");
        if (requestedLimit instanceof Number number) {
            limit = Math.max(1, Math.min(number.intValue(), 50));
        }

        return playerRepository.searchPublicProfiles(term, level, position, limit).stream()
                .map(this::toPublicPlayerSummary)
                .toList();
    }

    /** Returns a minimal public profile; private athlete measurements and contact data are excluded. */
    @Transactional
    public Optional<Map<String, Object>> getPlayerScoutProfile(UUID playerId) {
        return playerRepository.findPublicProfile(playerId).map(this::toPublicPlayerProfile);
    }

    private String readFilter(Map<String, Object> filters, String key, int maxLength) {
        Object value = filters.get(key);
        if (value == null) return null;
        if (!(value instanceof String text)) {
            throw new BadRequestException("Invalid filter: " + key);
        }
        String normalized = text.trim();
        if (normalized.length() > maxLength) {
            throw new BadRequestException("Filter too long: " + key);
        }
        return normalized.isEmpty() ? null : normalized;
    }

    private Map<String, Object> toPublicPlayerSummary(Player player) {
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("playerId", player.getId());
        result.put("displayName", safeDisplayName(player));
        result.put("avatarUrl", player.getAvatarUrl());
        result.put("bio", player.getBio());
        result.put("level", player.getLevel());
        result.put("position", player.getPreferredPosition() != null
                ? player.getPreferredPosition().getLabel() : null);
        result.put("verified", Boolean.TRUE.equals(player.getVerified()));
        return result;
    }

    private Map<String, Object> toPublicPlayerProfile(Player player) {
        Map<String, Object> result = toPublicPlayerSummary(player);
        result.put("publicProfile", true);
        playerCvRepository.findByPlayerIdNativeQuery(player.getId())
                .filter(cv -> Boolean.TRUE.equals(cv.getShareEnabled())
                        && cv.getShareToken() != null
                        && cv.getPublicUpdatedAt() != null
                        && !cv.getPublicUpdatedAt().isBefore(
                                OffsetDateTime.now().minusDays(cvTokenValidityDays)))
                .ifPresent(cv -> result.put("publicCvUrl",
                        publicBaseUrl + "/public/cv/" + cv.getShareToken()));
        return result;
    }

    /**
     * Returns only persisted rankings for players whose profiles are currently public.
     * Supported scopes are GLOBAL and ROLE; no score is synthesized when a ranking
     * has not been calculated and stored by the ranking pipeline.
     */
    @Transactional
    public List<Map<String, Object>> getPlayerRankings(String scope, String scopeValue) {
        String normalizedScope = scope == null ? "GLOBAL" : scope.trim().toUpperCase(java.util.Locale.ROOT);
        List<com.mvpiq.model.Ranking> rankings;
        if ("GLOBAL".equals(normalizedScope)) {
            rankings = rankingRepository.findGlobalRanking();
        } else if ("ROLE".equals(normalizedScope)) {
            String normalizedValue = scopeValue == null ? "" : scopeValue.trim().toUpperCase(java.util.Locale.ROOT);
            if (!java.util.Set.of("PG", "SG", "SF", "PF", "C").contains(normalizedValue)) {
                throw new BadRequestException("ROLE ranking scopeValue must be a supported basketball position");
            }
            rankings = rankingRepository.findByRoleCode(normalizedValue);
        } else {
            throw new BadRequestException("Unsupported ranking scope");
        }

        return rankings.stream()
                .filter(ranking -> ranking.getPlayer() != null
                        && ranking.getPlayer().getId() != null)
                .map(ranking -> {
                    Map<String, Object> item = new java.util.LinkedHashMap<>();
                    item.put("id", ranking.getId());
                    item.put("playerId", ranking.getPlayer().getId());
                    String displayName = ranking.getPlayer().getDisplayName();
                    item.put("playerName", displayName == null || displayName.isBlank()
                            ? "Atleta" : displayName.trim());
                    item.put("roleCode", "PLAYER");
                    item.put("score", ranking.getScore());
                    item.put("rankPosition", ranking.getRankPosition());
                    item.put("seasonYear", ranking.getSeasonYear());
                    return item;
                })
                .toList();
    }

    private String safeDisplayName(Player player) {
        String displayName = player.getDisplayName();
        return displayName == null || displayName.isBlank() ? "Atleta" : displayName.trim();
    }

}
