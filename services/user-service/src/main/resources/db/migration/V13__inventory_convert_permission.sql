-- Wholesale-to-retail conversion: an internal inventory transfer (cases -> single units). Users must sign in again to receive it.
INSERT INTO permissions (code, module, description) VALUES
 ('INVENTORY_CONVERT','INVENTORY','Convert wholesale cases into retail units');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'INVENTORY_CONVERT'
WHERE r.name IN ('SUPER_ADMIN','BRANCH_MANAGER','INVENTORY_MANAGER')
ON CONFLICT DO NOTHING;
