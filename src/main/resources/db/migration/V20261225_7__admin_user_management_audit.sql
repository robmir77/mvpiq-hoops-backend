CREATE TABLE admin_audit_log (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    actor_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    target_user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    action_code VARCHAR(50) NOT NULL,
    role_code VARCHAR(30),
    previous_value VARCHAR(40),
    new_value VARCHAR(40),
    reason VARCHAR(500) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_admin_audit_log_created_at
    ON admin_audit_log (created_at DESC);

CREATE INDEX idx_admin_audit_log_target_created_at
    ON admin_audit_log (target_user_id, created_at DESC);

COMMENT ON TABLE admin_audit_log IS
    'Append-only audit records for privileged account status and role assignment operations.';
