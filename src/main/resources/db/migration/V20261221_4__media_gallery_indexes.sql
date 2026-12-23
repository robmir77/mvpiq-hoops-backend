-- Media ownership and metadata are already present in the production schema.
-- This migration adds indexes used by the athlete media gallery and visibility filters.
CREATE INDEX IF NOT EXISTS idx_media_assets_owner_created
    ON media_assets(owner_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_media_assets_visibility
    ON media_assets(visibility, created_at DESC);
