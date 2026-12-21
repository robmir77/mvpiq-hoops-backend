-- Disattiva la vecchia voce Analisi Video: il relativo flusso non è più implementato
-- e puntava alla funzionalità legacy rimossa.
UPDATE navigation_sections
SET active = FALSE,
    updated_at = CURRENT_TIMESTAMP
WHERE section_key = 'video_analysis';
