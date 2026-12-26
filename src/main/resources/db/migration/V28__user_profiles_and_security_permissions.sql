ALTER TABLE app_user
    ADD COLUMN first_name VARCHAR(100) NULL,
    ADD COLUMN last_name VARCHAR(100) NULL,
    ADD COLUMN address VARCHAR(500) NULL,
    ADD COLUMN phone_number VARCHAR(32) NULL,
    ADD COLUMN birth_date DATE NULL,
    ADD COLUMN national_id CHAR(10) NULL,
    ADD UNIQUE KEY uq_app_user_national_id (national_id);

INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
    ('identity.profile.read', 'identity', 'Read user profile', 'ACTIVE'),
    ('identity.profile.update', 'identity', 'Update user profile', 'ACTIVE')
ON DUPLICATE KEY UPDATE permission_key = permission_key;
