-- Sample schema and data used to generate the EXPLAIN fixtures in fixtures/postgres/.
-- Synthetic data only. Deterministic (setseed) so plan shapes are reproducible.
DROP SCHEMA IF EXISTS dblens_fixture CASCADE;
CREATE SCHEMA dblens_fixture;
SET search_path = dblens_fixture;

SELECT setseed(0.42);

CREATE TABLE customers (
    id         BIGINT PRIMARY KEY,
    email      TEXT        NOT NULL,
    country    TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE orders (
    id          BIGINT PRIMARY KEY,
    customer_id BIGINT         NOT NULL REFERENCES customers (id),
    status      TEXT           NOT NULL,
    total       NUMERIC(10, 2) NOT NULL,
    created_at  TIMESTAMPTZ    NOT NULL
);

INSERT INTO customers
SELECT g,
       'user' || g || '@example.test',
       (ARRAY['CA', 'US', 'IN', 'GB', 'DE'])[1 + (g % 5)],
       TIMESTAMPTZ '2025-01-01' + (g || ' minutes')::interval
FROM generate_series(1, 20000) g;

INSERT INTO orders
SELECT g,
       1 + (g * 7919) % 20000,
       CASE WHEN g % 50 = 0 THEN 'pending' WHEN g % 10 = 0 THEN 'cancelled' ELSE 'shipped' END,
       round((random() * 500)::numeric, 2),
       TIMESTAMPTZ '2025-06-01' + (g || ' seconds')::interval
FROM generate_series(1, 200000) g;

CREATE INDEX idx_orders_customer_id ON orders (customer_id);

VACUUM ANALYZE customers;
VACUUM ANALYZE orders;
