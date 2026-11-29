-- Phase 16: writing off a bad debt is a head-office decision.
INSERT INTO permissions (code, module, description) VALUES
 ('CREDIT_WRITEOFF','CREDIT','Write off an overdue customer credit purchase as a bad debt');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'CREDIT_WRITEOFF'
WHERE r.name = 'SUPER_ADMIN';
