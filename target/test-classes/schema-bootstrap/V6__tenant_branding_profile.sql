CREATE TABLE tenant_branding_profile (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    display_name VARCHAR(200) NOT NULL,
    legal_name VARCHAR(250) NULL,
    public_slug VARCHAR(80) NULL,
    default_locale VARCHAR(20) NOT NULL DEFAULT 'fa-IR',
    time_zone VARCHAR(64) NOT NULL DEFAULT 'Asia/Tehran',
    currency_code CHAR(3) CHARACTER SET ascii COLLATE ascii_bin NOT NULL DEFAULT 'IRR',
    logo_file_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    primary_color CHAR(7) CHARACTER SET ascii COLLATE ascii_bin NULL,
    accent_color CHAR(7) CHARACTER SET ascii COLLATE ascii_bin NULL,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
        ON UPDATE CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_tenant_branding_profile_tenant
        FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CONSTRAINT uq_tenant_branding_profile_public_slug UNIQUE (public_slug),
    CONSTRAINT chk_tenant_branding_primary_color
        CHECK (primary_color IS NULL OR primary_color REGEXP '^#[0-9A-Fa-f]{6}$'),
    CONSTRAINT chk_tenant_branding_accent_color
        CHECK (accent_color IS NULL OR accent_color REGEXP '^#[0-9A-Fa-f]{6}$')
);

INSERT INTO tenant_branding_profile (tenant_id, display_name)
SELECT id, name FROM tenant;
