-- Event enhancements: event chat, waitlist, prizes and optional entry fee.
ALTER TABLE events
    ADD COLUMN IF NOT EXISTS conversation_id UUID,
    ADD COLUMN IF NOT EXISTS entry_fee_amount NUMERIC(10,2),
    ADD COLUMN IF NOT EXISTS entry_fee_currency VARCHAR(3) NOT NULL DEFAULT 'EUR',
    ADD COLUMN IF NOT EXISTS prize_description TEXT,
    ADD COLUMN IF NOT EXISTS allow_waitlist BOOLEAN NOT NULL DEFAULT TRUE;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'events_conversation_id_fk'
    ) THEN
        ALTER TABLE events
            ADD CONSTRAINT events_conversation_id_fk
            FOREIGN KEY (conversation_id) REFERENCES conversations(id);
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS idx_events_conversation_id
    ON events(conversation_id) WHERE conversation_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_event_participants_waitlist
    ON event_participants(event_id, joined_at)
    WHERE rsvp_status = 'WAITLISTED';
