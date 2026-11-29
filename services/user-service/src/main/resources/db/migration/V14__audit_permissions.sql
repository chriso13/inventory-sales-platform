-- Audit module: finer permissions. AUDIT_VIEW (existing) reads general and inventory lines;
-- FINANCIAL / SECURITY widen it; the rest are for the dashboard, the integrity check, exports, reports, alerts, settings.
INSERT INTO permissions (code, module, description) VALUES
 ('AUDIT_VIEW_FINANCIAL','ADMIN','Audit: also read financial lines (sales, payments, credit, purchasing amounts)'),
 ('AUDIT_VIEW_SECURITY','ADMIN','Audit: also read security lines (sign-ins, password and role changes)'),
 ('AUDIT_DASHBOARD','ADMIN','Audit: see the audit dashboard'),
 ('AUDIT_VERIFY','ADMIN','Audit: run the integrity check and take checkpoints'),
 ('AUDIT_EXPORT','ADMIN','Audit: export the audit trail to PDF or Excel'),
 ('AUDIT_REPORT_MANAGE','ADMIN','Audit: schedule and manage audit reports'),
 ('AUDIT_ALERT_MANAGE','ADMIN','Audit: manage audit alert rules'),
 ('AUDIT_SETTINGS','ADMIN','Audit: retention and audit settings');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code LIKE 'AUDIT\_%'
WHERE r.name = 'SUPER_ADMIN'
ON CONFLICT DO NOTHING;

-- A read-only Auditor, for an accountant or an external reviewer (works across all branches, cannot change anything).
INSERT INTO roles (name, description, system_role) VALUES
 ('AUDITOR','Reads the audit trail of the whole business, runs integrity checks and exports',TRUE);
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code IN
 ('AUDIT_VIEW','AUDIT_VIEW_FINANCIAL','AUDIT_VIEW_SECURITY','AUDIT_DASHBOARD','AUDIT_VERIFY','AUDIT_EXPORT','ALL_BRANCHES')
WHERE r.name = 'AUDITOR'
ON CONFLICT DO NOTHING;

-- A branch manager sees the audit trail of their own branch (general and inventory lines).
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code IN ('AUDIT_VIEW','AUDIT_DASHBOARD')
WHERE r.name = 'BRANCH_MANAGER'
ON CONFLICT DO NOTHING;
