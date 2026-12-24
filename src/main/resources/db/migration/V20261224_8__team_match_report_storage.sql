ALTER TABLE team_match_reports
    ADD COLUMN official_report_path VARCHAR(500),
    ADD COLUMN official_report_file_name VARCHAR(255),
    ADD COLUMN official_report_mime_type VARCHAR(100),
    ADD COLUMN official_report_size_bytes BIGINT;

ALTER TABLE team_match_reports
    ADD CONSTRAINT team_match_reports_attachment_mime_check
    CHECK (official_report_mime_type IS NULL OR official_report_mime_type IN ('application/pdf', 'image/jpeg', 'image/png')),
    ADD CONSTRAINT team_match_reports_attachment_size_check
    CHECK (official_report_size_bytes IS NULL OR official_report_size_bytes BETWEEN 1 AND 10485760);