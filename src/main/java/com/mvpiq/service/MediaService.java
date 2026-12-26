package com.mvpiq.service;

import com.mvpiq.dto.MediaAssetDTO;
import com.mvpiq.model.MediaAsset;
import com.mvpiq.enums.MediaType;
import com.mvpiq.repositories.MediaAssetRepository;
import com.mvpiq.repositories.UserRepository;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.File;
import java.io.IOException;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotFoundException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@ApplicationScoped
public class MediaService {

    @Inject
    MediaAssetRepository mediaRepo;

    @Inject
    EntityManager entityManager;

    @Inject
    SupabaseStorageService storageService;

    @Inject
    UserRepository userRepository;

    @Inject
    StorageDeletionOutboxService storageDeletionOutboxService;

    @Inject
    MediaPublicationConsentService publicationConsentService;

    @Inject
    GuardianConsentService guardianConsentService;

    @ConfigProperty(name = "supabase.bucket.private-videos", defaultValue = "private-videos")
    String privateVideosBucket;

    public List<MediaAssetDTO> getPublicVideos() {
        return mediaRepo.findPublic().stream()
                .filter(asset -> "SUPABASE".equalsIgnoreCase(asset.getStorageProvider())
                        && asset.getStoragePath() != null
                        && privateVideosBucket.equals(asset.getStorageBucket()))
                .filter(publicationConsentService::hasActiveConsent)
                .map(asset -> toDto(asset, null)).toList();
    }

    public List<MediaAssetDTO> getVideosByAthlete(UUID athleteId, UUID requesterId) {
        boolean owner = requesterId != null && requesterId.equals(athleteId);
        boolean verifiedGuardian = false;
        if (!owner && requesterId != null) {
            try {
                guardianConsentService.requireVerifiedGuardian(athleteId, requesterId);
                verifiedGuardian = true;
            } catch (ForbiddenException ignored) {
                // Non-owners without a verified guardian relationship see public media only.
            }
        }
        final boolean guardianAccess = verifiedGuardian;
        List<MediaAsset> assets = owner || guardianAccess
                ? mediaRepo.findByOwner(athleteId)
                : mediaRepo.findPublicByOwner(athleteId);
        return assets.stream()
                .filter(asset -> owner || guardianAccess || ("SUPABASE".equalsIgnoreCase(asset.getStorageProvider())
                        && asset.getStoragePath() != null
                        && privateVideosBucket.equals(asset.getStorageBucket())
                        && publicationConsentService.hasActiveConsent(asset)))
                // Verified guardians may see private asset metadata to make a consent decision,
                // but never receive a signed URL for the private original.
                .map(asset -> toDto(asset, owner ? requesterId : null)).toList();
    }

    @Transactional
    public MediaAssetDTO uploadVideo(File file, UUID userId, String title, String description, String visibility, String contentType) {
        if (file == null || !file.isFile() || file.length() == 0) throw new BadRequestException("Video file is empty");
        if (file.length() > 10L * 1024 * 1024) throw new BadRequestException("Video exceeds the 10 MB upload limit");
        VideoContentInspector.DetectedVideo detected;
        try {
            detected = VideoContentInspector.inspect(file);
        } catch (IOException e) {
            throw new BadRequestException("Unable to inspect uploaded video", e);
        }
        String mime = detected.mimeType();
        if (contentType != null && !contentType.isBlank()
                && !"application/octet-stream".equalsIgnoreCase(contentType)
                && !mime.equalsIgnoreCase(contentType.trim())) {
            throw new BadRequestException("Declared content type does not match the uploaded video");
        }
        String extension = detected.extension();
        String safeVisibility = visibility == null || visibility.isBlank() ? "PRIVATE" : visibility.toUpperCase();
        if (!"PRIVATE".equals(safeVisibility)) {
            throw new ForbiddenException("I nuovi video vengono salvati privatamente. La pubblicazione richiede il flusso di consenso dedicato.");
        }
        String targetBucket = privateVideosBucket;
        String path = userId + "/" + UUID.randomUUID() + extension;
        storageService.verifyPrivateVideoBucket(targetBucket);
        String privateUrl = storageService.uploadVideo(file, path, mime, targetBucket, false);
        MediaAsset entity = MediaAsset.builder()
                .ownerId(userId).title(title).description(description).storageUrl(privateUrl)
                .mediaType(MediaType.user_upload.toString()).mimeType(mime).fileSizeBytes(file.length())
                .visibility(safeVisibility).storageProvider("SUPABASE").storageBucket(targetBucket).storagePath(path)
                .createdAt(OffsetDateTime.now()).build();
        mediaRepo.persist(entity);
        return toDto(entity, userId);
    }

    @Transactional
    public MediaAssetDTO updateMedia(UUID userId, UUID mediaId, String title, String description, String visibility) {
        MediaAsset media = findMediaForUpdate(mediaId);
        if (media == null) throw new NotFoundException("Media not found");
        if (!userId.equals(media.getOwnerId())) throw new ForbiddenException("You can only edit your own media");
        if (visibility != null && !List.of("PRIVATE", "PUBLIC").contains(visibility.toUpperCase())) {
            throw new BadRequestException("Invalid media visibility");
        }
        if (visibility != null && "PUBLIC".equalsIgnoreCase(visibility)) {
            if (!privateVideosBucket.equals(media.getStorageBucket())) {
                throw new jakarta.ws.rs.WebApplicationException(
                        "Il video storico deve essere migrato in un bucket privato prima della pubblicazione.",
                        jakarta.ws.rs.core.Response.Status.CONFLICT);
            }
            if (!publicationConsentService.hasActiveConsent(media)) {
                throw new ForbiddenException("È necessario un consenso MEDIA_PUBLICATION attivo per questo video.");
            }
        }
        if (visibility != null && "PRIVATE".equalsIgnoreCase(visibility)
                && "PUBLIC".equalsIgnoreCase(media.getVisibility())) {
            publicationConsentService.revokeIfGranted(mediaId, userId);
        }
        media.setTitle(title);
        media.setDescription(description);
        if (visibility != null) media.setVisibility(visibility.toUpperCase());
        return toDto(media, userId);
    }

    @Transactional
    public void deleteMedia(UUID userId, UUID mediaId) {
        MediaAsset media = findMediaForUpdate(mediaId);
        if (media == null) throw new NotFoundException("Media not found");
        if (!userId.equals(media.getOwnerId())) throw new ForbiddenException("You can only delete your own media");
        publicationConsentService.revokeIfGranted(mediaId, userId);
        if (media.getStoragePath() != null && !media.getStoragePath().isBlank()) {
            if (!"SUPABASE".equalsIgnoreCase(media.getStorageProvider())
                    || media.getStoragePath().matches("(?i)^https?://.*")) {
                throw new BadRequestException("Unmapped media storage must be resolved before deletion.");
            }
            storageDeletionOutboxService.enqueueMediaDeletion(
                    userId,
                    mediaId,
                    media.getStorageBucket() != null ? media.getStorageBucket() : "videos",
                    media.getStoragePath());
        } else if (media.getStorageUrl() != null && !media.getStorageUrl().isBlank()) {
            var originalLocation = storageService.parseStorageObjectLocation(media.getStorageUrl());
            if (originalLocation.isPresent()) {
                storageDeletionOutboxService.enqueueMediaDeletion(
                        userId, mediaId, originalLocation.get().bucket(), originalLocation.get().objectPath());
            } else if (!media.getStorageUrl().matches("(?i)^https?://.*")) {
                throw new BadRequestException("Unmapped media storage must be resolved before deletion.");
            } else if (media.getStorageUrl().toLowerCase().contains("/storage/v1/object/")) {
                throw new BadRequestException("Unmapped Supabase object URL must be resolved before deletion.");
            }
        }
        if (media.getThumbnailUrl() != null && !media.getThumbnailUrl().isBlank()) {
            var thumbnailLocation = storageService.parseStorageObjectLocation(media.getThumbnailUrl());
            if (thumbnailLocation.isPresent()) {
                storageDeletionOutboxService.enqueueThumbnailDeletion(
                        userId, mediaId, thumbnailLocation.get().bucket(), thumbnailLocation.get().objectPath());
            } else if (!media.getThumbnailUrl().matches("(?i)^https?://.*")
                    || media.getThumbnailUrl().toLowerCase().contains("/storage/v1/object/")) {
                throw new BadRequestException("Unmapped media thumbnail storage must be resolved before deletion.");
            }
        }

        List<?> cvThumbnailRows = entityManager.createNativeQuery(
                "SELECT id, thumbnail_url FROM player_cv_highlights WHERE media_id = :mediaId " +
                "AND thumbnail_url IS NOT NULL AND length(trim(thumbnail_url)) > 0")
                .setParameter("mediaId", mediaId).getResultList();
        for (Object raw : cvThumbnailRows) {
            Object[] row = (Object[]) raw;
            UUID highlightId = (UUID) row[0];
            String thumbnailUrl = (String) row[1];
            var location = storageService.parseStorageObjectLocation(thumbnailUrl);
            if (location.isPresent()) {
                storageDeletionOutboxService.enqueueObjectDeletion(
                        userId, "CV_HIGHLIGHT_THUMBNAIL:" + highlightId,
                        "CV_HIGHLIGHT_THUMBNAIL", highlightId,
                        location.get().bucket(), location.get().objectPath());
                entityManager.createNativeQuery("UPDATE player_cv_highlights SET thumbnail_url = NULL WHERE id = :id")
                        .setParameter("id", highlightId).executeUpdate();
            } else if (thumbnailUrl.matches("(?i)^https?://.*")
                    && !thumbnailUrl.toLowerCase().contains("/storage/v1/object/")) {
                entityManager.createNativeQuery("UPDATE player_cv_highlights SET thumbnail_url = NULL WHERE id = :id")
                        .setParameter("id", highlightId).executeUpdate();
            } else {
                throw new BadRequestException("An unmapped CV highlight thumbnail must be resolved before deleting this media.");
            }
        }
        // The DB deletion and durable Storage intent share this transaction.
        // Storage is deleted asynchronously with retry; never lose the deletion intent on provider outage.
        mediaRepo.delete(media);
    }

    private MediaAsset findMediaForUpdate(UUID mediaId) {
        if (mediaId == null) throw new BadRequestException("Media is required");
        // Use the same per-asset lock as publication-consent changes so that
        // visibility transitions and deletion cannot race a grant/revocation.
        try {
            entityManager.createNativeQuery("SELECT id FROM media_assets WHERE id = :mediaId FOR UPDATE")
                    .setParameter("mediaId", mediaId).getSingleResult();
        } catch (jakarta.persistence.NoResultException missing) {
            throw new NotFoundException("Media not found");
        }
        MediaAsset media = mediaRepo.findById(mediaId);
        if (media == null) throw new NotFoundException("Media not found");
        return media;
    }

    private MediaAssetDTO toDto(MediaAsset m, UUID requesterId) {
        String resolvedUrl = m.getStorageUrl();
        String resolvedThumbnailUrl = null;
        String bucketName = m.getStorageBucket() != null ? m.getStorageBucket() : "videos";
        boolean isPrivateBucket = privateVideosBucket.equals(bucketName);
        boolean owner = requesterId != null && requesterId.equals(m.getOwnerId());
        boolean consentedPublic = "PUBLIC".equalsIgnoreCase(m.getVisibility())
                && publicationConsentService.hasActiveConsent(m);
        boolean mayViewAsset = owner || consentedPublic;
        if ("SUPABASE".equalsIgnoreCase(m.getStorageProvider())) {
            // Legacy public-bucket URLs are never returned by the API.
            resolvedUrl = null;
            if (m.getStoragePath() != null && isPrivateBucket && mayViewAsset) {
                storageService.verifyPrivateVideoBucket(bucketName);
                resolvedUrl = storageService.createSignedVideoUrl(m.getStoragePath(), 60, bucketName);
            }
        }

        // A thumbnail is part of the same private asset boundary as its original.
        // Never leak a raw Supabase object URL to a guardian or other non-owner;
        // authorized viewers receive a fresh short-lived URL instead.
        if (mayViewAsset && m.getThumbnailUrl() != null && !m.getThumbnailUrl().isBlank()) {
            var thumbnailLocation = storageService.parseStorageObjectLocation(m.getThumbnailUrl());
            if (thumbnailLocation.isPresent()) {
                resolvedThumbnailUrl = storageService.createSignedVideoUrl(
                        thumbnailLocation.get().objectPath(), 60, thumbnailLocation.get().bucket());
            } else if (!m.getThumbnailUrl().toLowerCase(java.util.Locale.ROOT).contains("/storage/v1/object/")) {
                resolvedThumbnailUrl = m.getThumbnailUrl();
            }
        }

        return MediaAssetDTO.builder()
                .id(m.getId())
                .title(m.getTitle())
                .description(m.getDescription())
                .mediaType(m.getMediaType())
                .storageUrl(resolvedUrl)
                .thumbnailUrl(resolvedThumbnailUrl)
                .durationSeconds(m.getDurationSeconds())
                .width(m.getWidth())
                .height(m.getHeight())
                .isOfficial(m.getIsOfficial())
                .ownerId(requesterId == null ? null : m.getOwnerId())
                .ownerDisplayName(m.getOwnerId() != null && userRepository.findById(m.getOwnerId()) != null ? userRepository.findById(m.getOwnerId()).getDisplayName() : null)
                .visibility(m.getVisibility())
                .mimeType(m.getMimeType())
                .fileSizeBytes(m.getFileSizeBytes())
                .createdAt(m.getCreatedAt())
                .build();
    }
}