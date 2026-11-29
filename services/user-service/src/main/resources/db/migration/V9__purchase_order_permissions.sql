-- Phase 14b: purchase orders. PO_APPROVE = approve orders of your own branch; PO_APPROVE_HQ = head office approval.
INSERT INTO permissions (code, module, description) VALUES
 ('PO_VIEW','PURCHASING','View purchase orders'),
 ('PO_CREATE','PURCHASING','Create, edit, submit and cancel purchase orders'),
 ('PO_APPROVE','PURCHASING','Approve or reject purchase orders of your branch'),
 ('PO_APPROVE_HQ','PURCHASING','Head office approval of large purchase orders'),
 ('PO_RECEIVE','PURCHASING','Receive goods against purchase orders'),
 ('PO_POLICY','PURCHASING','Change the purchase order approval limits');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code IN ('PO_VIEW','PO_CREATE','PO_APPROVE','PO_APPROVE_HQ','PO_RECEIVE','PO_POLICY')
WHERE r.name = 'SUPER_ADMIN'
   OR (r.name = 'BRANCH_MANAGER' AND p.code IN ('PO_VIEW','PO_CREATE','PO_APPROVE','PO_RECEIVE'))
   OR (r.name = 'INVENTORY_MANAGER' AND p.code IN ('PO_VIEW','PO_CREATE','PO_RECEIVE'));
