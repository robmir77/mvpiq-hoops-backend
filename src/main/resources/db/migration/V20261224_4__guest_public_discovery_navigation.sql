-- MVPiQ Hoops — allow GUEST role to discover public events and public media.
-- Private media management and event creation are hidden in the mobile UI for GUEST.
-- Apply only to Neon Validation; Production remains untouched.
BEGIN;

INSERT INTO role_permissions (role, section_id, can_access)
SELECT 'GUEST', section.id, TRUE
FROM navigation_sections section
WHERE section.section_key IN ('player_events', 'player_media')
  AND section.active = TRUE
ON CONFLICT (role, section_id) DO UPDATE
SET can_access = TRUE,
    updated_at = NOW();

COMMIT;
