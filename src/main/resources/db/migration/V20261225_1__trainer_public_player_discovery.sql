-- MVPiQ Hoops — allow TRAINER to discover public athlete profiles.
-- Scouting search returns only public player profiles; following remains a social
-- relationship and does not grant access to private training data.
-- Apply only to Neon Validation after review; never apply to Production here.
BEGIN;

INSERT INTO role_permissions (role, section_id, can_access)
SELECT 'TRAINER', section.id, TRUE
FROM navigation_sections section
WHERE section.section_key = 'scout_search'
  AND section.active = TRUE
ON CONFLICT (role, section_id) DO UPDATE
SET can_access = TRUE,
    updated_at = NOW();

COMMIT;
