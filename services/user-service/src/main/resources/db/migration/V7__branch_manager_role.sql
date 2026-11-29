-- Phase 13c: products are made available per branch, and branch managers run their own branch.
INSERT INTO permissions (code, module, description) VALUES
 ('PRODUCT_ASSIGN','PRODUCT','Make products available in a branch and set the branch price');

INSERT INTO roles (name, description, system_role) VALUES
 ('BRANCH_MANAGER','Runs one branch: its products, stock, sales, credit and branch reports',TRUE);

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'PRODUCT_ASSIGN'
WHERE r.name IN ('SUPER_ADMIN','INVENTORY_MANAGER');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code IN
  ('PRODUCT_VIEW','PRODUCT_CREATE','PRODUCT_EDIT','PRODUCT_ASSIGN','CATEGORY_MANAGE',
   'INVENTORY_VIEW','INVENTORY_ADJUST','CUSTOMER_VIEW','CUSTOMER_MANAGE',
   'SALE_VIEW','SALE_CREATE','SALE_CANCEL','PAYMENT_VIEW','PAYMENT_PROCESS','REFUND_PROCESS',
   'CREDIT_VIEW','CREDIT_MANAGE','CREDIT_PURCHASE','CREDIT_PAYMENT',
   'REPORT_VIEW','REPORT_GENERATE','REPORT_DOWNLOAD','BRANCH_VIEW')
WHERE r.name = 'BRANCH_MANAGER';
