-- Phase 17: cash register. OPERATE = open/close your own shift and record paid-in/out; VIEW = see every shift of the
-- branch; MANAGE = registers, settings, reviewing variances and closing someone else's shift.
INSERT INTO permissions (code, module, description) VALUES
 ('REGISTER_OPERATE','PAYMENT','Open and close your own cash register shift, record paid-in and paid-out'),
 ('REGISTER_VIEW','PAYMENT','View the cash register shifts of the branch'),
 ('REGISTER_MANAGE','PAYMENT','Manage registers and settings, review variances, close any shift');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'REGISTER_OPERATE'
WHERE r.name IN ('SUPER_ADMIN','BRANCH_MANAGER','CASHIER');
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code IN ('REGISTER_VIEW','REGISTER_MANAGE')
WHERE r.name IN ('SUPER_ADMIN','BRANCH_MANAGER');
