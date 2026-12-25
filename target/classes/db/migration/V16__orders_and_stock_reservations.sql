CREATE TABLE inventory_reservation (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    source_type VARCHAR(16) NOT NULL,
    source_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    warehouse_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    location_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    quantity DECIMAL(18,3) NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    settled_at TIMESTAMP(6) NULL,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_reservation_source (tenant_id, source_type, source_id, product_id),
    FOREIGN KEY (tenant_id, warehouse_id, location_id, product_id)
        REFERENCES inventory_balance(tenant_id, warehouse_id, location_id, product_id),
    CHECK (quantity > 0 AND status IN ('HELD', 'RELEASED', 'CONSUMED'))
);

CREATE TABLE commerce_cart (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (tenant_id, actor_id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

CREATE TABLE commerce_cart_item (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    quantity DECIMAL(18,3) NOT NULL,
    PRIMARY KEY (tenant_id, actor_id, product_id),
    FOREIGN KEY (tenant_id, actor_id) REFERENCES commerce_cart(tenant_id, actor_id),
    FOREIGN KEY (tenant_id, product_id) REFERENCES catalog_product(tenant_id, id),
    CHECK (quantity > 0)
);

CREATE TABLE commerce_order (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    warehouse_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    location_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    total DECIMAL(19,2) NOT NULL,
    status VARCHAR(24) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_order_request (tenant_id, request_id),
    FOREIGN KEY (tenant_id, warehouse_id, location_id) REFERENCES inventory_location(tenant_id, warehouse_id, id),
    CHECK (total >= 0 AND status IN ('RESERVED', 'CANCELLED', 'FULFILLED', 'PARTIALLY_RETURNED', 'RETURNED'))
);

CREATE TABLE commerce_order_line (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sku VARCHAR(80) NOT NULL,
    product_name VARCHAR(200) NOT NULL,
    variant_label VARCHAR(200) NULL,
    unit_name VARCHAR(40) NOT NULL,
    unit_price DECIMAL(19,2) NOT NULL,
    unit_discount DECIMAL(19,2) NOT NULL,
    quantity DECIMAL(18,3) NOT NULL,
    returned_quantity DECIMAL(18,3) NOT NULL DEFAULT 0,
    line_total DECIMAL(19,2) NOT NULL,
    PRIMARY KEY (tenant_id, order_id, product_id),
    FOREIGN KEY (tenant_id, order_id) REFERENCES commerce_order(tenant_id, id),
    FOREIGN KEY (tenant_id, product_id) REFERENCES catalog_product(tenant_id, id),
    CHECK (quantity > 0 AND returned_quantity >= 0 AND returned_quantity <= quantity)
);

CREATE TABLE commerce_return (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    quantity DECIMAL(18,3) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, request_id),
    FOREIGN KEY (tenant_id, order_id, product_id) REFERENCES commerce_order_line(tenant_id, order_id, product_id),
    CHECK (quantity > 0)
);

CREATE TABLE commerce_order_event (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_type VARCHAR(24) NOT NULL,
    reference_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    KEY ix_order_event (tenant_id, order_id, occurred_at),
    FOREIGN KEY (tenant_id, order_id) REFERENCES commerce_order(tenant_id, id)
);
