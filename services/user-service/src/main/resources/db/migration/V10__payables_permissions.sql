-- Phase 15: accounts payable. AP_CREATE = record and void supplier bills; AP_PAY = pay (and void a payment).
INSERT INTO permissions (code, module, description) VALUES
 ('AP_VIEW','PURCHASING','View supplier bills, payments and the aging'),
 ('AP_CREATE','PURCHASING','Record and void supplier bills'),
 ('AP_PAY','PURCHASING','Pay supplier bills and void payments');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code IN ('AP_VIEW','AP_CREATE','AP_PAY')
WHERE r.name IN ('SUPER_ADMIN','BRANCH_MANAGER');
