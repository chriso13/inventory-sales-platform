-- Organization: business settings, branches, warehouses, exchange rates
INSERT INTO permissions (code, module, description) VALUES
 ('BRANCH_VIEW','ORGANIZATION','View branches, warehouses and exchange rates'),
 ('BRANCH_MANAGE','ORGANIZATION','Create and edit branches and warehouses'),
 ('BUSINESS_MANAGE','ORGANIZATION','Change business type, multi-branch switch, default currency and exchange rates');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN ('BRANCH_VIEW','BRANCH_MANAGE','BUSINESS_MANAGE')
WHERE r.name = 'SUPER_ADMIN'
   OR (r.name IN ('SALES_MANAGER','REPORTING_MANAGER') AND p.code = 'BRANCH_VIEW');
