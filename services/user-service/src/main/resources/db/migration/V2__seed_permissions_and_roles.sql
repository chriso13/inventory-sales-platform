INSERT INTO permissions (code, module, description) VALUES
 ('PRODUCT_VIEW','PRODUCT','View products'),
 ('PRODUCT_CREATE','PRODUCT','Create products'),
 ('PRODUCT_EDIT','PRODUCT','Edit products'),
 ('PRODUCT_DELETE','PRODUCT','Delete products'),
 ('CATEGORY_MANAGE','PRODUCT','Manage categories and subcategories'),
 ('INVENTORY_VIEW','INVENTORY','View inventory and stock movements'),
 ('INVENTORY_ADJUST','INVENTORY','Adjust inventory / record stock in and out'),
 ('CUSTOMER_VIEW','CUSTOMER','View customers'),
 ('CUSTOMER_MANAGE','CUSTOMER','Create and edit customers'),
 ('SALE_VIEW','SALES','View sales history'),
 ('SALE_CREATE','SALES','Create sales (POS)'),
 ('SALE_CANCEL','SALES','Cancel sales'),
 ('PAYMENT_VIEW','PAYMENT','View payments'),
 ('PAYMENT_PROCESS','PAYMENT','Accept cash, check and card payments'),
 ('REFUND_PROCESS','PAYMENT','Process refunds'),
 ('REPORT_VIEW','REPORTING','View reports'),
 ('REPORT_GENERATE','REPORTING','Generate reports manually'),
 ('REPORT_DOWNLOAD','REPORTING','Download reports'),
 ('REPORT_RECEIVE_EMAIL','REPORTING','Receive scheduled reports by email'),
 ('REPORT_MANAGE_RECIPIENTS','REPORTING','Manage report schedules and recipients'),
 ('USER_MANAGE','ADMIN','Manage users'),
 ('ROLE_MANAGE','ADMIN','Manage roles and permissions'),
 ('SETTINGS_MANAGE','ADMIN','Manage application settings'),
 ('AUDIT_VIEW','ADMIN','View audit logs'),
 ('NOTIFICATION_MANAGE','ADMIN','Manage email notification settings');

INSERT INTO roles (name, description, system_role) VALUES
 ('SUPER_ADMIN','Full access to the application',TRUE),
 ('INVENTORY_MANAGER','Manages products and inventory',TRUE),
 ('SALES_MANAGER','Manages sales, refunds and sales reports',TRUE),
 ('SALES_REPRESENTATIVE','Processes sales at the POS',TRUE),
 ('REPORTING_MANAGER','Generates, downloads and receives reports',TRUE),
 ('CASHIER','Processes sales and accepts payments',TRUE);

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM roles r
JOIN permissions p ON
     r.name = 'SUPER_ADMIN'
  OR (r.name = 'INVENTORY_MANAGER' AND p.code IN
        ('PRODUCT_VIEW','PRODUCT_CREATE','PRODUCT_EDIT','PRODUCT_DELETE','CATEGORY_MANAGE',
         'INVENTORY_VIEW','INVENTORY_ADJUST','REPORT_VIEW'))
  OR (r.name = 'SALES_MANAGER' AND p.code IN
        ('PRODUCT_VIEW','INVENTORY_VIEW','CUSTOMER_VIEW','CUSTOMER_MANAGE','SALE_VIEW','SALE_CREATE',
         'SALE_CANCEL','PAYMENT_VIEW','REFUND_PROCESS','REPORT_VIEW'))
  OR (r.name = 'SALES_REPRESENTATIVE' AND p.code IN
        ('PRODUCT_VIEW','INVENTORY_VIEW','CUSTOMER_VIEW','CUSTOMER_MANAGE','SALE_VIEW','SALE_CREATE'))
  OR (r.name = 'REPORTING_MANAGER' AND p.code IN
        ('REPORT_VIEW','REPORT_GENERATE','REPORT_DOWNLOAD','REPORT_RECEIVE_EMAIL','REPORT_MANAGE_RECIPIENTS'))
  OR (r.name = 'CASHIER' AND p.code IN
        ('PRODUCT_VIEW','CUSTOMER_VIEW','SALE_VIEW','SALE_CREATE','PAYMENT_VIEW','PAYMENT_PROCESS'));
