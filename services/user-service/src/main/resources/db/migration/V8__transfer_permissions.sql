-- Phase 13c-2: stock transfers between branches. The sender requests, the sending manager approves, the receiver confirms.
INSERT INTO permissions (code, module, description) VALUES
 ('TRANSFER_REQUEST','INVENTORY','Request a stock transfer to another branch'),
 ('TRANSFER_APPROVE','INVENTORY','Approve or reject transfers leaving your branch'),
 ('TRANSFER_RECEIVE','INVENTORY','Confirm receipt of transfers arriving in your branch');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code IN ('TRANSFER_REQUEST','TRANSFER_APPROVE','TRANSFER_RECEIVE')
WHERE r.name IN ('SUPER_ADMIN','BRANCH_MANAGER')
   OR (r.name = 'INVENTORY_MANAGER' AND p.code IN ('TRANSFER_REQUEST','TRANSFER_RECEIVE'));
