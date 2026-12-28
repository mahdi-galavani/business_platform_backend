ALTER TABLE commerce_order
    ADD COLUMN customer_name VARCHAR(200) NULL,
    ADD COLUMN customer_phone VARCHAR(32) NULL,
    ADD COLUMN delivery_address VARCHAR(500) NULL;
