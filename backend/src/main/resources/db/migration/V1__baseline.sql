-- Baseline migration. Proves Flyway runs against the database; holds no product or user data.
-- Shared reports (the only planned persisted data) arrive in a later migration. See docs/ARCHITECTURE.md.
CREATE TABLE app_info (
    key   TEXT PRIMARY KEY,
    value TEXT NOT NULL
);

INSERT INTO app_info (key, value) VALUES ('schema_baseline', '1');
