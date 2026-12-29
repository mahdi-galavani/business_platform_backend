-- Storefront (shop + academy catalog) tables backing the public storefront API contract.
-- Every row is tenant scoped; ids follow the public contract (e.g. fdg-01, crs-01, shp-express).

CREATE TABLE storefront_product (
    tenant_id       CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id              VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    sku             VARCHAR(64) NULL,
    name            VARCHAR(200) NOT NULL,
    category        VARCHAR(100) NOT NULL,
    subtitle        VARCHAR(255) NULL,
    type            VARCHAR(160) NULL,
    price           BIGINT NOT NULL,
    old_price       BIGINT NULL,
    rating          VARCHAR(16) NULL,
    reviews_count   INT NOT NULL DEFAULT 0,
    tag             VARCHAR(80) NULL,
    in_stock        BOOLEAN NOT NULL DEFAULT TRUE,
    stock_count     INT NOT NULL DEFAULT 0,
    image           VARCHAR(500) NULL,
    visual_tone     VARCHAR(20) NOT NULL DEFAULT 'linen',
    variants_json   JSON NOT NULL,
    specs_json      JSON NOT NULL,
    benefits_json   JSON NOT NULL,
    description     TEXT NULL,
    sort_order      INT NOT NULL DEFAULT 0,
    active          BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_storefront_product_sku (tenant_id, sku),
    KEY ix_storefront_product_active (tenant_id, active, sort_order),
    CONSTRAINT fk_storefront_product_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CONSTRAINT chk_storefront_product_price CHECK (price >= 0),
    CONSTRAINT chk_storefront_product_old_price CHECK (old_price IS NULL OR old_price >= price),
    CONSTRAINT chk_storefront_product_stock CHECK (stock_count >= 0)
);

CREATE TABLE storefront_product_review (
    tenant_id         CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id                VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id        VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id           CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NULL,
    author_name       VARCHAR(120) NOT NULL,
    rating            SMALLINT NOT NULL,
    comment           TEXT NOT NULL,
    verified_purchase BOOLEAN NOT NULL DEFAULT FALSE,
    created_at        TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    KEY ix_storefront_review_product (tenant_id, product_id, created_at),
    CONSTRAINT fk_storefront_review_product FOREIGN KEY (tenant_id, product_id)
        REFERENCES storefront_product(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT chk_storefront_review_rating CHECK (rating BETWEEN 1 AND 5)
);

CREATE TABLE storefront_course (
    tenant_id       CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id              VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    code            VARCHAR(40) NOT NULL,
    title           VARCHAR(200) NOT NULL,
    category        VARCHAR(100) NOT NULL,
    level           VARCHAR(40) NOT NULL,
    format          VARCHAR(40) NOT NULL,
    hours           INT NOT NULL DEFAULT 0,
    lessons         INT NOT NULL DEFAULT 0,
    price           BIGINT NOT NULL,
    old_price       BIGINT NULL,
    rating          VARCHAR(16) NULL,
    students        INT NOT NULL DEFAULT 0,
    instructor      VARCHAR(120) NOT NULL,
    instructor_role VARCHAR(160) NULL,
    tag             VARCHAR(80) NULL,
    image           VARCHAR(500) NULL,
    cover_tone      VARCHAR(20) NOT NULL DEFAULT 'espresso',
    next_cohort     VARCHAR(100) NULL,
    summary         TEXT NULL,
    syllabus_json   JSON NOT NULL,
    sort_order      INT NOT NULL DEFAULT 0,
    active          BOOLEAN NOT NULL DEFAULT TRUE,
    created_at      TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at      TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_storefront_course_code (tenant_id, code),
    KEY ix_storefront_course_active (tenant_id, active, sort_order),
    CONSTRAINT fk_storefront_course_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CONSTRAINT chk_storefront_course_price CHECK (price >= 0),
    CONSTRAINT chk_storefront_course_old_price CHECK (old_price IS NULL OR old_price >= price)
);

CREATE TABLE storefront_article (
    tenant_id   CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id          VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    category    VARCHAR(100) NOT NULL,
    title       VARCHAR(240) NOT NULL,
    read_time   VARCHAR(60) NULL,
    date_label  VARCHAR(60) NULL,
    excerpt     TEXT NULL,
    sort_order  INT NOT NULL DEFAULT 0,
    active      BOOLEAN NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    CONSTRAINT fk_storefront_article_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

CREATE TABLE storefront_testimonial (
    tenant_id    CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id           VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name         VARCHAR(120) NOT NULL,
    role         VARCHAR(160) NULL,
    organization VARCHAR(200) NULL,
    quote        TEXT NOT NULL,
    sort_order   INT NOT NULL DEFAULT 0,
    active       BOOLEAN NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    CONSTRAINT fk_storefront_testimonial_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

CREATE TABLE storefront_address (
    tenant_id      CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id             VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id        CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    label          VARCHAR(80) NOT NULL,
    recipient_name VARCHAR(120) NOT NULL,
    phone          VARCHAR(24) NOT NULL,
    province       VARCHAR(80) NOT NULL,
    city           VARCHAR(80) NOT NULL,
    street_address TEXT NOT NULL,
    postal_code    VARCHAR(20) NOT NULL,
    note           TEXT NULL,
    is_default     BOOLEAN NOT NULL DEFAULT FALSE,
    created_at     TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at     TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    KEY ix_storefront_address_user (tenant_id, user_id, is_default),
    CONSTRAINT fk_storefront_address_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

CREATE TABLE storefront_shipping_method (
    tenant_id           CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id                  VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    code                VARCHAR(40) NOT NULL,
    title               VARCHAR(120) NOT NULL,
    description         TEXT NULL,
    eta_label           VARCHAR(100) NULL,
    base_fee            BIGINT NOT NULL DEFAULT 0,
    free_over           BIGINT NULL,
    requires_date_slot  BOOLEAN NOT NULL DEFAULT FALSE,
    time_slots_json     JSON NOT NULL,
    sort_order          INT NOT NULL DEFAULT 0,
    active              BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_storefront_shipping_code (tenant_id, code),
    CONSTRAINT fk_storefront_shipping_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CONSTRAINT chk_storefront_shipping_fee CHECK (base_fee >= 0)
);

CREATE TABLE storefront_payment_method (
    tenant_id         CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id                VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    code              VARCHAR(40) NOT NULL,
    title             VARCHAR(120) NOT NULL,
    description       TEXT NULL,
    badge             VARCHAR(60) NULL,
    bank_details_json JSON NULL,
    sort_order        INT NOT NULL DEFAULT 0,
    active            BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_storefront_payment_code (tenant_id, code),
    CONSTRAINT fk_storefront_payment_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id)
);

CREATE TABLE storefront_coupon (
    tenant_id     CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    code          VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title         VARCHAR(160) NOT NULL,
    type          VARCHAR(20) NOT NULL,
    value         BIGINT NOT NULL DEFAULT 0,
    min_subtotal  BIGINT NOT NULL DEFAULT 0,
    max_discount  BIGINT NULL,
    usage_limit   INT NULL,
    used_count    INT NOT NULL DEFAULT 0,
    expires_at    TIMESTAMP(6) NULL,
    active        BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (tenant_id, code),
    CONSTRAINT fk_storefront_coupon_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CONSTRAINT chk_storefront_coupon_type CHECK (type IN ('percent', 'fixed', 'free_shipping')),
    CONSTRAINT chk_storefront_coupon_value CHECK (value >= 0),
    CONSTRAINT chk_storefront_coupon_used CHECK (used_count >= 0)
);

CREATE TABLE storefront_order (
    tenant_id                CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id                       VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    request_id               VARCHAR(128) NOT NULL,
    order_code               VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    user_id                  CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status                   VARCHAR(40) NOT NULL,
    shipping_method_id       VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    shipping_method_code     VARCHAR(40) NOT NULL,
    shipping_method_title    VARCHAR(120) NOT NULL,
    requested_delivery_date  DATE NULL,
    time_slot                VARCHAR(60) NULL,
    tracking_number          VARCHAR(80) NULL,
    carrier_name             VARCHAR(120) NULL,
    payment_method_id        VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payment_method_code      VARCHAR(40) NOT NULL,
    payment_method_title     VARCHAR(120) NOT NULL,
    address_snapshot_json    JSON NOT NULL,
    subtotal                 BIGINT NOT NULL DEFAULT 0,
    product_savings          BIGINT NOT NULL DEFAULT 0,
    coupon_code              VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NULL,
    coupon_discount          BIGINT NOT NULL DEFAULT 0,
    shipping_fee             BIGINT NOT NULL DEFAULT 0,
    tax_amount               BIGINT NOT NULL DEFAULT 0,
    total                    BIGINT NOT NULL DEFAULT 0,
    currency                 VARCHAR(8) NOT NULL DEFAULT 'IRT',
    note                     TEXT NULL,
    delivered_at             TIMESTAMP(6) NULL,
    created_at               TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    updated_at               TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6) ON UPDATE CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_storefront_order_request (tenant_id, request_id),
    UNIQUE KEY uq_storefront_order_code (tenant_id, order_code),
    KEY ix_storefront_order_user (tenant_id, user_id, created_at),
    KEY ix_storefront_order_status (tenant_id, status, created_at),
    CONSTRAINT fk_storefront_order_tenant FOREIGN KEY (tenant_id) REFERENCES tenant(id),
    CONSTRAINT chk_storefront_order_status CHECK (status IN (
        'PENDING_PAYMENT', 'AWAITING_VERIFICATION', 'PAID', 'PREPARING', 'SHIPPED',
        'DELIVERED', 'CANCELLED', 'RETURN_REQUESTED', 'RETURNED')),
    CONSTRAINT chk_storefront_order_total CHECK (total >= 0)
);

CREATE TABLE storefront_order_item (
    id            BIGINT NOT NULL AUTO_INCREMENT,
    tenant_id     CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id      VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    product_id    VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    name_snapshot VARCHAR(200) NOT NULL,
    category      VARCHAR(100) NULL,
    variant       VARCHAR(120) NULL,
    unit_price    BIGINT NOT NULL,
    old_price     BIGINT NULL,
    quantity      INT NOT NULL,
    line_total    BIGINT NOT NULL,
    image         VARCHAR(500) NULL,
    sort_order    INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    KEY ix_storefront_order_item_order (tenant_id, order_id, sort_order),
    CONSTRAINT fk_storefront_order_item_order FOREIGN KEY (tenant_id, order_id)
        REFERENCES storefront_order(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_storefront_order_item_product FOREIGN KEY (tenant_id, product_id)
        REFERENCES storefront_product(tenant_id, id),
    CONSTRAINT chk_storefront_order_item_qty CHECK (quantity > 0),
    CONSTRAINT chk_storefront_order_item_price CHECK (unit_price >= 0)
);

CREATE TABLE storefront_payment_transaction (
    tenant_id          CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id                 VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id           VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    method_code        VARCHAR(40) NOT NULL,
    status             VARCHAR(40) NOT NULL,
    amount             BIGINT NOT NULL,
    reference_code     VARCHAR(120) NULL,
    bank_tracking_code VARCHAR(120) NULL,
    gateway_payload    JSON NULL,
    paid_at            TIMESTAMP(6) NULL,
    created_at         TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    KEY ix_storefront_payment_order (tenant_id, order_id, created_at),
    CONSTRAINT fk_storefront_payment_order FOREIGN KEY (tenant_id, order_id)
        REFERENCES storefront_order(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT chk_storefront_payment_status CHECK (status IN ('PENDING', 'PAID', 'FAILED', 'AWAITING_VERIFICATION'))
);

CREATE TABLE storefront_order_timeline_event (
    tenant_id   CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id          VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id    VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status      VARCHAR(40) NOT NULL,
    title       VARCHAR(160) NOT NULL,
    description TEXT NULL,
    occurred_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    KEY ix_storefront_timeline_order (tenant_id, order_id, occurred_at),
    CONSTRAINT fk_storefront_timeline_order FOREIGN KEY (tenant_id, order_id)
        REFERENCES storefront_order(tenant_id, id) ON DELETE CASCADE
);

CREATE TABLE storefront_return_request (
    tenant_id   CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    id          VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_id    VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    order_code  VARCHAR(40) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    reason      VARCHAR(160) NOT NULL,
    description TEXT NOT NULL,
    status      VARCHAR(40) NOT NULL DEFAULT 'SUBMITTED',
    created_at  TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    PRIMARY KEY (tenant_id, id),
    UNIQUE KEY uq_storefront_return_order (tenant_id, order_id),
    CONSTRAINT fk_storefront_return_order FOREIGN KEY (tenant_id, order_id)
        REFERENCES storefront_order(tenant_id, id) ON DELETE CASCADE,
    CONSTRAINT chk_storefront_return_status CHECK (status IN ('SUBMITTED', 'APPROVED', 'REJECTED', 'REFUNDED'))
);
