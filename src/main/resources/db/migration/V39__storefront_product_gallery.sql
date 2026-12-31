ALTER TABLE storefront_product
    MODIFY category VARCHAR(200) NOT NULL DEFAULT '',
    ADD category_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    ADD gallery_json JSON NULL,
    ADD deleted_at TIMESTAMP(6) NULL,
    ADD FOREIGN KEY (tenant_id,category_id) REFERENCES catalog_category(tenant_id,id);

ALTER TABLE storefront_order_item MODIFY category VARCHAR(200) NULL;

UPDATE storefront_product product
JOIN (SELECT tenant_id,name,MIN(id) AS id FROM catalog_category GROUP BY tenant_id,name) category_row
ON category_row.tenant_id=product.tenant_id AND category_row.name=product.category
SET product.category_id=category_row.id;

CREATE TABLE storefront_photo (
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL PRIMARY KEY,
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    content_type VARCHAR(16) NOT NULL,
    payload MEDIUMBLOB NOT NULL,
    FOREIGN KEY (tenant_id,product_id) REFERENCES storefront_product(tenant_id,id) ON DELETE CASCADE
);
