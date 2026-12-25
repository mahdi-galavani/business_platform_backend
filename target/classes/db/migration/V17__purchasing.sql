CREATE TABLE purchase_supplier (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    partner_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    name VARCHAR(200) NOT NULL,
    payment_terms VARCHAR(500) NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (tenant_id, id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

CREATE TABLE purchase_request (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(16) NOT NULL,
    reason VARCHAR(500) NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CHECK (status IN ('OPEN', 'ORDERED', 'CANCELLED'))
);

CREATE TABLE purchase_request_line (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    quantity DECIMAL(18,3) NOT NULL,
    PRIMARY KEY (tenant_id, request_id, product_id),
    FOREIGN KEY (tenant_id, request_id) REFERENCES purchase_request(tenant_id, id),
    FOREIGN KEY (tenant_id, product_id) REFERENCES catalog_product(tenant_id, id),
    CHECK (quantity > 0)
);

CREATE TABLE purchase_order (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    supplier_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    supplier_name VARCHAR(200) NOT NULL,
    payment_terms VARCHAR(500) NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    status VARCHAR(24) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_purchase_order_request (tenant_id, request_id),
    FOREIGN KEY (tenant_id, supplier_id) REFERENCES purchase_supplier(tenant_id, id),
    FOREIGN KEY (tenant_id, request_id) REFERENCES purchase_request(tenant_id, id),
    CHECK (status IN ('DRAFT', 'OPEN', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CANCELLED'))
);

CREATE TABLE purchase_order_line (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sku VARCHAR(80) NOT NULL,
    product_name VARCHAR(200) NOT NULL,
    unit_name VARCHAR(40) NOT NULL,
    quantity DECIMAL(18,3) NOT NULL,
    unit_price DECIMAL(19,2) NOT NULL,
    received_quantity DECIMAL(18,3) NOT NULL DEFAULT 0,
    returned_quantity DECIMAL(18,3) NOT NULL DEFAULT 0,
    invoiced_quantity DECIMAL(18,3) NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id, order_id, product_id),
    FOREIGN KEY (tenant_id, order_id) REFERENCES purchase_order(tenant_id, id),
    FOREIGN KEY (tenant_id, product_id) REFERENCES catalog_product(tenant_id, id),
    CHECK (quantity > 0 AND unit_price >= 0 AND received_quantity >= 0 AND received_quantity <= quantity
        AND returned_quantity >= 0 AND invoiced_quantity >= 0 AND returned_quantity + invoiced_quantity <= received_quantity)
);

CREATE TABLE purchase_receipt (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    warehouse_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    location_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    fingerprint VARCHAR(2000) NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_purchase_receipt_request (tenant_id, request_id),
    FOREIGN KEY (tenant_id, order_id) REFERENCES purchase_order(tenant_id, id),
    FOREIGN KEY (tenant_id, warehouse_id, location_id) REFERENCES inventory_location(tenant_id, warehouse_id, id)
);

CREATE TABLE purchase_receipt_line (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    quantity DECIMAL(18,3) NOT NULL,
    returned_quantity DECIMAL(18,3) NOT NULL DEFAULT 0,
    PRIMARY KEY (tenant_id, receipt_id, product_id),
    FOREIGN KEY (tenant_id, receipt_id) REFERENCES purchase_receipt(tenant_id, id),
    FOREIGN KEY (tenant_id, product_id) REFERENCES catalog_product(tenant_id, id),
    CHECK (quantity > 0 AND returned_quantity >= 0 AND returned_quantity <= quantity)
);

CREATE TABLE purchase_return (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    quantity DECIMAL(18,3) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_purchase_return_request (tenant_id, request_id),
    FOREIGN KEY (tenant_id, receipt_id, product_id) REFERENCES purchase_receipt_line(tenant_id, receipt_id, product_id),
    CHECK (quantity > 0)
);

CREATE TABLE purchase_invoice (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    supplier_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    invoice_number VARCHAR(100) NOT NULL,
    invoice_date DATE NOT NULL,
    currency CHAR(3) CHARACTER SET ascii NOT NULL,
    extra_cost DECIMAL(19,2) NOT NULL,
    total DECIMAL(19,2) NOT NULL,
    status VARCHAR(24) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_supplier_invoice (tenant_id, supplier_id, invoice_number),
    FOREIGN KEY (tenant_id, order_id) REFERENCES purchase_order(tenant_id, id),
    FOREIGN KEY (tenant_id, supplier_id) REFERENCES purchase_supplier(tenant_id, id),
    CHECK (extra_cost >= 0 AND total >= 0 AND status IN ('MATCHED', 'PRICE_VARIANCE'))
);

CREATE TABLE purchase_invoice_line (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    invoice_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    quantity DECIMAL(18,3) NOT NULL,
    unit_price DECIMAL(19,2) NOT NULL,
    line_total DECIMAL(19,2) NOT NULL,
    PRIMARY KEY (tenant_id, invoice_id, product_id),
    FOREIGN KEY (tenant_id, invoice_id) REFERENCES purchase_invoice(tenant_id, id),
    FOREIGN KEY (tenant_id, product_id) REFERENCES catalog_product(tenant_id, id),
    CHECK (quantity > 0 AND unit_price >= 0 AND line_total >= 0)
);

CREATE TABLE purchase_event (
    tenant_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    resource_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    actor_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    KEY ix_purchase_event (tenant_id, resource_id, occurred_at),
    FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

INSERT INTO platform_permission (permission_key, module_key, description, status) VALUES
('purchasing.read', 'purchasing', 'Read purchasing records', 'ACTIVE'),
('purchasing.manage', 'purchasing', 'Manage purchasing records', 'ACTIVE')
ON DUPLICATE KEY UPDATE permission_key = permission_key;
