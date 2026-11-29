-- Bootstrap administrator. Its credential is created by auth-service on first start (same fixed UUID).
INSERT INTO users (id, username, email, full_name, language)
VALUES ('00000000-0000-0000-0000-000000000001', 'admin', 'admin@example.com', 'System Administrator', 'en');

INSERT INTO user_roles (user_id, role_id)
SELECT '00000000-0000-0000-0000-000000000001', id FROM roles WHERE name = 'SUPER_ADMIN';
