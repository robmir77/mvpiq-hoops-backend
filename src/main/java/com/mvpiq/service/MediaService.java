package com.mvpiq.service;

import com.mvpiq.dto.MediaAssetDTO;
import com.mvpiq.model.MediaAsset;
import com.mvpiq.enums.MediaType;
import com.mvpiq.repositories.MediaAssetRepository;
import com.mvpiq.repositories.UserRepository;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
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
    SupabaseStorageService storageService;

    @Inject
    UserRepository userRepository;

    @ConfigProperty(name = "supabase.bucket.private-videos", defaultValue = "private-videos")
    String privateVideosBucket;

    public List<MediaAssetDTO> getPublicVideos() {
        return mediaRepo.findPublic().stream().map(asset -> toDto(asset, null)).toList();
    }

    public List<MediaAssetDTO> getVideosByAthlete(UUID athleteId, UUID requesterId) {
        List<MediaAsset> assets = requesterId != null && requesterId.equals(athleteId)
                ? mediaRepo.findByOwner(athleteId)
                : mediaRepo.findPublicByOwner(athleteId);
        return assets.stream().map(asset -> toDto(asset, requesterId)).toList();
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
        if (!List.of("PRIVATE", "PUBLIC").contains(safeVisibility)) throw new BadRequestException("Invalid media visibility");
        String targetBucket = "PUBLIC".equals(safeVisibility) ? "videos" : privateVideosBucket;
        String path = userId + "/" + UUID.randomUUID() + extension;
        String publicUrl = storageService.uploadVideo(file, path, mime, targetBucket, "PUBLIC".equals(safeVisibility));
        MediaAsset entity = MediaAsset.builder()
                .ownerId(userId).title(title).description(description).storageUrl(publicUrl)
                .mediaType(MediaType.user_upload.toString()).mimeType(mime).fileSizeBytes(file.length())
                .visibility(safeVisibility).storageProvider("SUPABASE").storageBucket(targetBucket).storagePath(path)
                .createdAt(OffsetDateTime.now()).build();
        mediaRepo.persist(entity);
        return toDto(entity, userId);
    }

    @Transactional
    public MediaAssetDTO updateMedia(UUID userId, UUID mediaId, String title, String description, String visibility) {
        MediaAsset media = mediaRepo.findById(mediaId);
        if (media == null) throw new NotFoundException("Media not found");
        if (!userId.equals(media.getOwnerId())) throw new ForbiddenException("You can only edit your own media");
        if (visibility != null && !List.of("PRIVATE", "PUBLIC").contains(visibility.toUpperCase())) {
            throw new BadRequestException("Invalid media visibility");
        }
        media.setTitle(title);
        media.setDescription(description);
        if (visibility != null) media.setVisibility(visibility.toUpperCase());
        return toDto(media, userId);
    }

    @Transactional
    public void deleteMedia(UUID userId, UUID mediaId) {
        MediaAsset media = mediaRepo.findById(mediaId);
        if (media == null) throw new NotFoundException("Media not found");
        if (!userId.equals(media.getOwnerId())) throw new ForbiddenException("You can only delete your own media");
        if ("SUPABASE".equalsIgnoreCase(media.getStorageProvider()) && media.getStoragePath() != null) {
            storageService.deleteVideo(media.getStoragePath(), media.getStorageBucket() != null ? media.getStorageBucket() : "videos");
        }
        mediaRepo.delete(media);
    }

    private MediaAssetDTO toDto(MediaAsset m, UUID requesterId) {
        String resolvedUrl = m.getStorageUrl();
        String bucketName = m.getStorageBucket() != null ? m.getStorageBucket() : "videos";
        boolean isPrivateBucket = privateVideosBucket.equals(bucketName);
        if ("SUPABASE".equalsIgnoreCase(m.getStorageProvider()) && m.getStoragePath() != null
                && isPrivateBucket
                && ("PUBLIC".equalsIgnoreCase(m.getVisibility()) || (requesterId != null && requesterId.equals(m.getOwnerId())))) {
            resolvedUrl = storageService.createSignedVideoUrl(m.getStoragePath(), 900, bucketName);
        }


        return MediaAssetDTO.builder()
                .id(m.getId())
                .title(m.getTitle())
                .description(m.getDescription())
                .mediaType(m.getMediaType())
                .storageUrl(resolvedUrl)
                .thumbnailUrl(m.getThumbnailUrl())
                .durationSeconds(m.getDurationSeconds())
                .width(m.getWidth())
                .height(m.getHeight())
                .isOfficial(m.getIsOfficial())
                .ownerId(m.getOwnerId())
                .ownerDisplayName(m.getOwnerId() != null && userRepository.findById(m.getOwnerId()) != null ? userRepository.findById(m.getOwnerId()).getDisplayName() : null)
                .visibility(m.getVisibility())
                .mimeType(m.getMimeType())
                .fileSizeBytes(m.getFileSizeBytes())
                .createdAt(m.getCreatedAt())
                .build();
    }
}