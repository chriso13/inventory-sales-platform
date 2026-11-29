-- Customer credit (buy now, pay later)
INSERT INTO permissions (code, module, description) VALUES
 ('CREDIT_VIEW','CREDIT','View credit accounts, balances, statements and the credit dashboard'),
 ('CREDIT_MANAGE','CREDIT','Create credit accounts, change limits and status, set payment terms'),
 ('CREDIT_PURCHASE','CREDIT','Charge a sale to a customer''s credit at the POS'),
 ('CREDIT_PAYMENT','CREDIT','Record credit repayments (cash, check, card)');

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON p.code IN ('CREDIT_VIEW','CREDIT_MANAGE','CREDIT_PURCHASE','CREDIT_PAYMENT')
WHERE r.name = 'SUPER_ADMIN'
   OR (r.name = 'SALES_MANAGER' AND p.code IN ('CREDIT_VIEW','CREDIT_MANAGE','CREDIT_PURCHASE','CREDIT_PAYMENT'))
   OR (r.name IN ('CASHIER','SALES_REPRESENTATIVE') AND p.code IN ('CREDIT_VIEW','CREDIT_PURCHASE','CREDIT_PAYMENT'))
   OR (r.name = 'REPORTING_MANAGER' AND p.code = 'CREDIT_VIEW');
