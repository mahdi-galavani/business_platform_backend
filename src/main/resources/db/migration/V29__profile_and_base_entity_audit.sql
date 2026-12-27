ALTER TABLE app_user
    ADD COLUMN description VARCHAR(1000) NULL,
    ADD COLUMN profile_image_url VARCHAR(1000) NULL,
    ADD COLUMN updated_at TIMESTAMP(6) NULL,
    ADD COLUMN created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD COLUMN updated_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD COLUMN ip VARCHAR(45) NULL;

UPDATE app_user SET updated_at = created_at WHERE updated_at IS NULL;

ALTER TABLE app_user
    ADD CONSTRAINT app_user_created_by_fk FOREIGN KEY (created_by) REFERENCES app_user(id),
    ADD CONSTRAINT app_user_updated_by_fk FOREIGN KEY (updated_by) REFERENCES app_user(id);
