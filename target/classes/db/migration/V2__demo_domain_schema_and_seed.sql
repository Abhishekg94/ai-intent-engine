-- Demo Domain Tables & Seed Data for Local/Test General-Use-Case Intents

CREATE TABLE demo_products (
    product_id           VARCHAR(32)    PRIMARY KEY,
    name                 VARCHAR(120)   NOT NULL,
    unit_price           NUMERIC(12,2)  NOT NULL,
    currency             VARCHAR(8)     NOT NULL DEFAULT 'INR',
    stock_quantity       INT            NOT NULL,
    active               BOOLEAN        NOT NULL DEFAULT TRUE
);

CREATE TABLE demo_addresses (
    address_id           VARCHAR(64)    PRIMARY KEY,
    tenant_id            VARCHAR(64)    NOT NULL,
    principal_id         VARCHAR(128)   NOT NULL,
    label                VARCHAR(32)    NOT NULL,
    city                 VARCHAR(64)    NOT NULL,
    postal_code          VARCHAR(16)    NOT NULL,
    is_default           BOOLEAN        NOT NULL DEFAULT FALSE
);
CREATE INDEX idx_addr_owner ON demo_addresses (tenant_id, principal_id);

CREATE TABLE demo_orders (
    order_id                   VARCHAR(36)    PRIMARY KEY,
    tenant_id                  VARCHAR(64)    NOT NULL,
    principal_id               VARCHAR(128)   NOT NULL,
    product_id                 VARCHAR(32)    NOT NULL REFERENCES demo_products(product_id),
    quantity                   INT            NOT NULL,
    delivery_type              VARCHAR(16)    NOT NULL,
    delivery_address_id        VARCHAR(64)    NOT NULL,
    total_amount               NUMERIC(12,2)  NOT NULL,
    currency                   VARCHAR(8)     NOT NULL DEFAULT 'INR',
    order_status               VARCHAR(32)    NOT NULL,
    downstream_idempotency_key VARCHAR(64)    UNIQUE,
    created_at                 TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_orders_owner ON demo_orders (tenant_id, principal_id);

CREATE TABLE demo_tickets (
    ticket_id                  VARCHAR(36)    PRIMARY KEY,
    tenant_id                  VARCHAR(64)    NOT NULL,
    principal_id               VARCHAR(128)   NOT NULL,
    subject                    VARCHAR(200)   NOT NULL,
    category                   VARCHAR(32)    NOT NULL,
    priority                   VARCHAR(16)    NOT NULL,
    description                TEXT           NOT NULL,
    contact_email              VARCHAR(255),
    ticket_status              VARCHAR(32)    NOT NULL,
    downstream_idempotency_key VARCHAR(64)    UNIQUE,
    created_at                 TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX idx_tickets_owner ON demo_tickets (tenant_id, principal_id);

-- Seed Products
INSERT INTO demo_products (product_id, name, unit_price, currency, stock_quantity, active) VALUES
    ('P501', 'Ergonomic Wireless Mouse', 1200.00, 'INR', 50, TRUE),
    ('P502', 'Mechanical Keyboard Pro', 4500.00, 'INR', 25, TRUE),
    ('P503', '27-inch 4K Studio Monitor', 24000.00, 'INR', 10, TRUE),
    ('P504', 'USB-C Docking Station', 3200.00, 'INR', 0, TRUE);

-- Seed Addresses (two tenants and multiple users for AuthZ/BOLA tests)
INSERT INTO demo_addresses (address_id, tenant_id, principal_id, label, city, postal_code, is_default) VALUES
    ('ADDR-HOME-1', 'tenant-a', 'user-1', 'HOME', 'Bengaluru', '560001', TRUE),
    ('ADDR-WORK-1', 'tenant-a', 'user-1', 'WORK', 'Bengaluru', '560103', FALSE),
    ('ADDR-HOME-2', 'tenant-a', 'user-2', 'HOME', 'Mumbai', '400001', TRUE),
    ('ADDR-B-1',    'tenant-b', 'user-b1', 'HOME', 'Delhi', '110001', TRUE);

-- Seed Orders
INSERT INTO demo_orders (order_id, tenant_id, principal_id, product_id, quantity, delivery_type, delivery_address_id, total_amount, currency, order_status, downstream_idempotency_key, created_at) VALUES
    ('ORD-1001', 'tenant-a', 'user-1', 'P501', 2, 'EXPRESS',  'ADDR-HOME-1', 2400.00,  'INR', 'SHIPPED',   'seed-key-1001', CURRENT_TIMESTAMP),
    ('ORD-1002', 'tenant-a', 'user-1', 'P502', 1, 'STANDARD', 'ADDR-WORK-1', 4500.00,  'INR', 'DELIVERED', 'seed-key-1002', CURRENT_TIMESTAMP),
    ('ORD-2001', 'tenant-a', 'user-2', 'P503', 1, 'EXPRESS',  'ADDR-HOME-2', 24000.00, 'INR', 'CREATED',   'seed-key-2001', CURRENT_TIMESTAMP),
    ('ORD-3001', 'tenant-b', 'user-b1','P501', 3, 'STANDARD', 'ADDR-B-1',    3600.00,  'INR', 'CREATED',   'seed-key-3001', CURRENT_TIMESTAMP);
