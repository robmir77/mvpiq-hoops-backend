package com.mvpiq.service;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@ApplicationScoped
public class StorageReconciliationService {
    @Inject EntityManager entityManager;


    public record FindingItem(UUID id, String bucket, String objectPath, String findingType,
                              String firstSeenAt, String lastSeenAt, int occurrences) {}

    @Transactional
    public List<FindingItem> listOpenFindings(int requestedLimit) {
        int limit = Math.max(1, Math.min(requestedLimit, 500));
        List<?> rows = entityManager.createNativeQuery(
                "SELECT id, bucket, object_path, finding_type, first_seen_at::text, " +
                "last_seen_at::text, occurrences FROM storage_reconciliation_findings " +
                "WHERE status = 'REVIEW_REQUIRED' ORDER BY last_seen_at DESC LIMIT :limit")
                .setParameter("limit", limit).getResultList();
        List<FindingItem> findings = new java.util.ArrayList<>();
        for (Object raw : rows) {
            Object[] row = (Object[]) raw;
            findings.add(new FindingItem((UUID) row[0], (String) row[1], (String) row[2],
                    (String) row[3], (String) row[4], (String) row[5],
                    ((Number) row[6]).intValue()));
        }
        return findings;
    }

    @Transactional
    public int recordBucketInventory(String bucket, List<String> listedObjects,
                                     String reportsBucket, String videosBucket,
                                     String privateVideosBucket) {
        Set<String> objects = new HashSet<>(listedObjects);
        Set<String> references = loadKnownPaths(bucket, reportsBucket);
        // Legacy shot-event paths have no persisted bucket. Exclude them from
        // orphan findings until their bucket can be established; do not pretend
        // the same path is referenced in both buckets or report false missing objects.
        Set<String> ambiguousLegacyPaths = loadLegacyClipPaths(bucket, videosBucket, privateVideosBucket);
        Set<String> unreferenced = new HashSet<>(objects);
        unreferenced.removeAll(references);
        unreferenced.removeAll(ambiguousLegacyPaths);
        Set<String> missing = new HashSet<>(references);
        missing.removeAll(objects);
        missing.removeAll(loadPendingDeletionPaths(bucket));

        for (String path : unreferenced) upsert(bucket, path, "UNREFERENCED_OBJECT");
        for (String path : missing) upsert(bucket, path, "MISSING_OBJECT");

        List<?> existing = entityManager.createNativeQuery(
                "SELECT id, object_path, finding_type FROM storage_reconciliation_findings " +
                "WHERE bucket = :bucket AND status = 'REVIEW_REQUIRED'")
                .setParameter("bucket", bucket).getResultList();
        int open = 0;
        for (Object raw : existing) {
            Object[] row = (Object[]) raw;
            UUID id = (UUID) row[0];
            String path = (String) row[1];
            String type = (String) row[2];
            boolean stillOpen = "UNREFERENCED_OBJECT".equals(type)
                    ? unreferenced.contains(path)
                    : missing.contains(path);
            if (stillOpen) {
                open++;
            } else {
                entityManager.createNativeQuery(
                        "UPDATE storage_reconciliation_findings SET status = 'RESOLVED', resolved_at = now() WHERE id = :id")
                        .setParameter("id", id).executeUpdate();
            }
        }
        return open;
    }

    private Set<String> loadKnownPaths(String bucket, String reportsBucket) {
        String sql =
                "SELECT storage_path FROM media_assets WHERE COALESCE(storage_bucket, 'videos') = :bucket " +
                "AND storage_path IS NOT NULL AND storage_path !~* '^https?://' " +
                "UNION SELECT official_report_path FROM team_match_reports WHERE :bucket = :reportsBucket " +
                "AND official_report_path IS NOT NULL AND official_report_path !~* '^https?://' " +
                "UNION SELECT split_part(regexp_replace(avatar_url, '^.*?/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/', ''), '?', 1) " +
                "FROM users WHERE avatar_url ~* ('/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/') " +
                "UNION SELECT split_part(regexp_replace(logo_url, '^.*?/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/', ''), '?', 1) " +
                "FROM teams WHERE logo_url ~* ('/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/') " +
                "UNION SELECT split_part(regexp_replace(cert_doc_url, '^.*?/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/', ''), '?', 1) " +
                "FROM creator_certifications WHERE cert_doc_url ~* ('/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/') " +
                "UNION SELECT split_part(regexp_replace(thumbnail_url, '^.*?/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/', ''), '?', 1) " +
                "FROM media_assets WHERE thumbnail_url ~* ('/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/') " +
                "UNION SELECT split_part(regexp_replace(thumbnail_url, '^.*?/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/', ''), '?', 1) " +
                "FROM player_cv_highlights WHERE thumbnail_url ~* ('/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/') " +
                "UNION SELECT split_part(regexp_replace(icon_url, '^.*?/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/', ''), '?', 1) " +
                "FROM badges WHERE icon_url ~* ('/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/') " +
                "UNION SELECT split_part(regexp_replace(storage_url, '^.*?/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/', ''), '?', 1) " +
                "FROM media_assets WHERE storage_url ~* ('/storage/v1/object/(public/|sign/|authenticated/)?' || :bucket || '/') " +
                "UNION SELECT object_path FROM storage_deletion_outbox WHERE bucket = :bucket " +
                "AND status IN ('PENDING','PROCESSING','RETRY','DEAD_LETTER')";
        List<?> rows = entityManager.createNativeQuery(sql)
                .setParameter("bucket", bucket)
                .setParameter("reportsBucket", reportsBucket)
                .getResultList();
        Set<String> paths = new HashSet<>();
        for (Object row : rows) {
            if (row instanceof String path && !path.isBlank() && !path.contains("..")) paths.add(path);
        }
        return paths;
    }

    private Set<String> loadLegacyClipPaths(String bucket, String videosBucket, String privateVideosBucket) {
        if (!bucket.equals(videosBucket) && !bucket.equals(privateVideosBucket)) return Set.of();
        List<?> rows = entityManager.createNativeQuery(
                "SELECT video_clip_path FROM shot_events WHERE video_clip_path IS NOT NULL " +
                "AND video_clip_path !~* '^https?://'").getResultList();
        Set<String> paths = new HashSet<>();
        for (Object row : rows) if (row instanceof String path && !path.isBlank()) paths.add(path);
        return paths;
    }

    private Set<String> loadPendingDeletionPaths(String bucket) {
        List<?> rows = entityManager.createNativeQuery(
                "SELECT object_path FROM storage_deletion_outbox WHERE bucket = :bucket " +
                "AND status IN ('PENDING','PROCESSING','RETRY')")
                .setParameter("bucket", bucket).getResultList();
        Set<String> paths = new HashSet<>();
        for (Object row : rows) if (row instanceof String path && !path.isBlank()) paths.add(path);
        return paths;
    }

    private void upsert(String bucket, String path, String findingType) {
        if (path == null || path.isBlank() || path.startsWith("/") || path.endsWith("/") || path.contains("//")
                || path.contains("..") || path.matches("(?i)^https?://.*")
                || bucket == null || !bucket.matches("[A-Za-z0-9._-]{1,100}")) return;
        entityManager.createNativeQuery(
                "INSERT INTO storage_reconciliation_findings " +
                "(id, bucket, object_path, finding_type, status, first_seen_at, last_seen_at, occurrences) " +
                "VALUES (gen_random_uuid(), :bucket, :path, :type, 'REVIEW_REQUIRED', now(), now(), 1) " +
                "ON CONFLICT (bucket, object_path, finding_type) DO UPDATE SET " +
                "status = 'REVIEW_REQUIRED', last_seen_at = now(), resolved_at = NULL, " +
                "occurrences = storage_reconciliation_findings.occurrences + 1")
                .setParameter("bucket", bucket)
                .setParameter("path", path)
                .setParameter("type", findingType)
                .executeUpdate();
    }
}
