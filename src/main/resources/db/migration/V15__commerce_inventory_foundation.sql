CREATE TABLE catalog_category (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(200) NOT NULL,
    PRIMARY KEY (tenant_id, id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

CREATE TABLE catalog_product (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    category_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    parent_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    sku VARCHAR(80) NOT NULL,
    name VARCHAR(200) NOT NULL,
    variant_label VARCHAR(200) NULL,
    unit_name VARCHAR(40) NOT NULL,
    price DECIMAL(19,2) NOT NULL,
    discount_amount DECIMAL(19,2) NOT NULL DEFAULT 0,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_catalog_sku (tenant_id, sku),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    FOREIGN KEY (tenant_id, category_id) REFERENCES catalog_category(tenant_id, id),
    FOREIGN KEY (tenant_id, parent_id) REFERENCES catalog_product(tenant_id, id),
    CHECK (price >= 0 AND discount_amount >= 0 AND discount_amount <= price)
);

CREATE TABLE inventory_warehouse (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(200) NOT NULL,
    PRIMARY KEY (tenant_id, id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

CREATE TABLE inventory_location (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    warehouse_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name VARCHAR(200) NOT NULL,
    PRIMARY KEY (tenant_id, warehouse_id, id),
    FOREIGN KEY (tenant_id, warehouse_id) REFERENCES inventory_warehouse(tenant_id, id)
);

CREATE TABLE inventory_balance (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    warehouse_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    location_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    on_hand DECIMAL(18,3) NOT NULL DEFAULT 0,
    reserved DECIMAL(18,3) NOT NULL DEFAULT 0,
    minimum_quantity DECIMAL(18,3) NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id, warehouse_id, location_id, product_id),
    FOREIGN KEY (tenant_id, warehouse_id, location_id) REFERENCES inventory_location(tenant_id, warehouse_id, id),
    FOREIGN KEY (tenant_id, product_id) REFERENCES catalog_product(tenant_id, id),
    CHECK (on_hand >= 0 AND reserved >= 0 AND reserved <= on_hand AND minimum_quantity >= 0)
);

CREATE TABLE inventory_movement (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    warehouse_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    location_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    quantity_delta DECIMAL(18,3) NOT NULL,
    movement_type VARCHAR(20) NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    leg INT NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reference_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    reason VARCHAR(500) NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_inventory_request (tenant_id, request_id, leg),
    FOREIGN KEY (tenant_id, warehouse_id, location_id, product_id)
        REFERENCES inventory_balance(tenant_id, warehouse_id, location_id, product_id),
    CHECK (quantity_delta <> 0)
);

CREATE TABLE inventory_operation (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    fingerprint VARCHAR(1000) NOT NULL,
    PRIMARY KEY (tenant_id, request_id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
('commerce.read', 'commerce', 'Read catalog and orders', 'ACTIVE'),
('commerce.manage', 'commerce', 'Manage catalog and orders', 'ACTIVE'),
('inventory.read', 'inventory', 'Read inventory', 'ACTIVE'),
('inventory.manage', 'inventory', 'Manage inventory', 'ACTIVE')
ON DUPLICATE KEY UPDATE permission_key = permission_key;
