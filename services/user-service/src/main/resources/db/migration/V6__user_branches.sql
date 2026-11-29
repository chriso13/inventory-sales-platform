-- Every user works at one branch; transfers are kept as history. Head office users (ALL_BRANCHES) also have a home branch.
INSERT INTO permissions (code, module, description) VALUES
 ('USER_TRANSFER','ADMIN','Transfer a user to another branch'),
 ('ALL_BRANCHES','ADMIN','Head office: work in any branch or in All branches (reports, read-only)');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code IN ('USER_TRANSFER','ALL_BRANCHES')
WHERE r.name = 'SUPER_ADMIN' OR (r.name = 'REPORTING_MANAGER' AND p.code = 'ALL_BRANCHES');

ALTER TABLE users ADD COLUMN branch_id UUID;      -- id lives in branch-service (no cross-database foreign key)
UPDATE users SET branch_id = '00000000-0000-0000-0000-0000000000b1';
ALTER TABLE users ALTER COLUMN branch_id SET NOT NULL;
CREATE INDEX idx_users_branch ON users (branch_id);

CREATE TABLE user_assignments (
    id         UUID         PRIMARY KEY,
    user_id    UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    branch_id  UUID         NOT NULL,
    started_at TIMESTAMPTZ  NOT NULL DEFAULT now(),
    ended_at   TIMESTAMPTZ,
    changed_by VARCHAR(64),
    reason     VARCHAR(300)
);
CREATE INDEX idx_assignments_user ON user_assignments (user_id, started_at DESC);
CREATE UNIQUE INDEX uq_one_open_assignment ON user_assignments (user_id) WHERE ended_at IS NULL;

INSERT INTO user_assignments (id, user_id, branch_id, reason, changed_by)
SELECT gen_random_uuid(), id, branch_id, 'Initial assignment to the Main Branch', 'system' FROM users;
