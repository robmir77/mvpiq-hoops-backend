-- MVPiQ Hoops: explicit role-based navigation permissions.
-- Apply only to an isolated validation/test database. Do not run on production without a reviewed rollout.
-- This is a data migration; the application currently has no automatic Flyway/Liquibase runner.

BEGIN;

INSERT INTO role_permissions (id, role, section_id, can_access, created_at, updated_at)
SELECT gen_random_uuid(), r.code, n.id, FALSE, NOW(), NOW()
FROM roles r
CROSS JOIN navigation_sections n
ON CONFLICT (role, section_id) DO NOTHING;

UPDATE role_permissions
SET can_access = FALSE, updated_at = NOW();

UPDATE role_permissions rp
SET can_access = TRUE, updated_at = NOW()
FROM roles r, navigation_sections n
WHERE rp.role = r.code
  AND rp.section_id = n.id
  AND (
    (r.code = 'ADMIN' AND n.active = TRUE)
    OR (r.code = 'PLAYER' AND n.section_key IN (
      'player_workouts', 'player_training', 'manual_workout', 'game_scoreboard',
      'player_stats', 'ranking', 'player_journal', 'player_events', 'player_media',
      'player_cv', 'player_friends', 'profile', 'trainer_ai', 'messages',
      'notifications', 'settings'
    ))
    OR (r.code = 'TRAINER' AND n.section_key IN (
      'ranking', 'player_events', 'player_media', 'player_friends', 'profile',
      'trainer_programs', 'trainer_clients', 'trainer_exercises', 'trainer_ai',
      'messages', 'notifications', 'settings'
    ))
    OR (r.code = 'SCOUT' AND n.section_key IN (
      'ranking', 'profile', 'scout_search', 'scout_rankings', 'scout_reports',
      'messages', 'notifications', 'settings'
    ))
    OR (r.code = 'CREATOR' AND n.section_key IN (
      'profile', 'creator_content', 'creator_templates', 'creator_analytics',
      'messages', 'notifications', 'settings'
    ))
  );

COMMIT;

-- GUEST intentionally receives no authenticated navigation permissions yet.
-- Public discovery/content/events require a separate anonymous/public API contract;
-- do not expose authenticated profile, messaging, or management screens as a substitute.
