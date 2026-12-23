-- MVPiQ social graph: symmetric friendships, directional requests and user blocking.
CREATE TABLE IF NOT EXISTS user_friendships (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_low_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    user_high_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    requester_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    recipient_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    accepted_at TIMESTAMPTZ,
    CONSTRAINT uk_user_friendships_pair UNIQUE (user_low_id, user_high_id),
    CONSTRAINT chk_user_friendships_order CHECK (user_low_id < user_high_id),
    CONSTRAINT chk_user_friendships_not_self CHECK (user_low_id <> user_high_id),
    CONSTRAINT chk_user_friendships_status CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED')),
    CONSTRAINT chk_user_friendships_direction CHECK (requester_id <> recipient_id)
);
CREATE INDEX IF NOT EXISTS idx_user_friendships_incoming ON user_friendships(recipient_id, created_at DESC) WHERE status = 'PENDING';
CREATE INDEX IF NOT EXISTS idx_user_friendships_outgoing ON user_friendships(requester_id, created_at DESC) WHERE status = 'PENDING';
CREATE INDEX IF NOT EXISTS idx_user_friendships_accepted_low ON user_friendships(user_low_id) WHERE status = 'ACCEPTED';
CREATE INDEX IF NOT EXISTS idx_user_friendships_accepted_high ON user_friendships(user_high_id) WHERE status = 'ACCEPTED';

CREATE TABLE IF NOT EXISTS user_blocks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    blocker_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    blocked_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_user_blocks_pair UNIQUE (blocker_id, blocked_id),
    CONSTRAINT chk_user_blocks_not_self CHECK (blocker_id <> blocked_id)
);
CREATE INDEX IF NOT EXISTS idx_user_blocks_blocked ON user_blocks(blocked_id);

INSERT INTO navigation_sections (section_key, title, description, icon, sort_order, active, created_at, updated_at)
VALUES ('player_friends', 'Amici', 'Trova giocatori, gestisci amicizie e richieste.', 'users-round', 18, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
ON CONFLICT (section_key) DO UPDATE SET
    title = EXCLUDED.title,
    description = EXCLUDED.description,
    icon = EXCLUDED.icon,
    active = TRUE,
    updated_at = CURRENT_TIMESTAMP;

INSERT INTO role_permissions (role, section_id, can_access)
SELECT roles.role, ns.id, TRUE
FROM navigation_sections ns
CROSS JOIN (VALUES ('PLAYER'), ('TRAINER'), ('ADMIN')) AS roles(role)
WHERE ns.section_key = 'player_friends'
ON CONFLICT (role, section_id) DO UPDATE
SET can_access = EXCLUDED.can_access, updated_at = CURRENT_TIMESTAMP;
