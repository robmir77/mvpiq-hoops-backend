-- MVPiQ Hoops — expose the Organization/Team workspace in role-based navigation.
-- Apply only to Neon Validation; Production remains untouched.
BEGIN;

INSERT INTO navigation_sections
    (section_key, title, description, icon, icon_color, sort_order, active)
VALUES
    ('organizations_teams', 'Squadre', 'Organizzazioni e squadre', 'users', '#F97316', 34, TRUE)
ON CONFLICT (section_key) DO UPDATE
SET title = EXCLUDED.title,
    description = EXCLUDED.description,
    icon = EXCLUDED.icon,
    icon_color = EXCLUDED.icon_color,
    sort_order = EXCLUDED.sort_order,
    active = TRUE,
    updated_at = NOW();

INSERT INTO role_permissions (role, section_id, can_access)
SELECT access.role, section.id, TRUE
FROM navigation_sections section
CROSS JOIN (VALUES ('ADMIN'), ('TRAINER'), ('PLAYER')) AS access(role)
WHERE section.section_key = 'organizations_teams'
ON CONFLICT (role, section_id) DO UPDATE
SET can_access = TRUE,
    updated_at = NOW();

COMMIT;
