CREATE TABLE cms_page (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    slug VARCHAR(120) NOT NULL,
    title VARCHAR(200) NOT NULL,
    summary VARCHAR(500) NULL,
    content_markdown MEDIUMTEXT NOT NULL,
    seo_title VARCHAR(70) NULL,
    seo_description VARCHAR(320) NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    published_at TIMESTAMP(6) NULL,
    created_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    updated_by CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (id),
    UNIQUE KEY uq_cms_page_tenant_slug (tenant_id, slug),
    KEY ix_cms_page_publication (tenant_id, status, published_at),
    CONSTRAINT fk_cms_page_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CONSTRAINT fk_cms_page_created_by FOREIGN KEY (created_by) REFERENCES app_user(id),
    CONSTRAINT fk_cms_page_updated_by FOREIGN KEY (updated_by) REFERENCES app_user(id),
    CONSTRAINT chk_cms_page_status CHECK (status IN ('DRAFT', 'PUBLISHED'))
);

INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
('cms.page.read', 'cms', 'Read tenant website pages', 'ACTIVE'),
('cms.page.manage', 'cms', 'Manage and publish tenant website pages', 'ACTIVE')
ON DUPLICATE KEY UPDATE permission_key = VALUES(permission_key);
