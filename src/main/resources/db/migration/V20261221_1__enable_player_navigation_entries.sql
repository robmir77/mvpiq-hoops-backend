-- Abilita le sezioni di navigazione esistenti e aggiunge le voci per le nuove funzionalità atleta.
-- Le autorizzazioni per ruoli diversi da PLAYER/ADMIN restano invariate.

UPDATE navigation_sections
SET active = TRUE,
    updated_at = CURRENT_TIMESTAMP
WHERE active = FALSE;

INSERT INTO navigation_sections (section_key, title, description, icon, sort_order, active)
VALUES
    ('manual_workout', 'Workout Manuale', 'Registra manualmente tiri da 2 e 3 punti senza usare la fotocamera.', 'clipboard-pen-line', 24, TRUE),
    ('game_scoreboard', 'Tabellone', 'Gestisci il punteggio, il cronometro e i falli di una partita.', 'clipboard-list', 25, TRUE)
ON CONFLICT (section_key) DO UPDATE
SET title = EXCLUDED.title,
    description = EXCLUDED.description,
    icon = EXCLUDED.icon,
    sort_order = EXCLUDED.sort_order,
    active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

INSERT INTO role_permissions (role, section_id, can_access)
SELECT roles.role_code, ns.id, TRUE
FROM navigation_sections ns
CROSS JOIN (VALUES ('PLAYER'), ('ADMIN')) AS roles(role_code)
WHERE ns.section_key IN ('manual_workout', 'game_scoreboard', 'ai_training_tools')
ON CONFLICT (role, section_id) DO UPDATE
SET can_access = TRUE,
    updated_at = CURRENT_TIMESTAMP;
