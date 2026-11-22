CREATE TABLE catalog_state (
    id bigint PRIMARY KEY CHECK (id = 1),
    catalog_revision bigint NOT NULL DEFAULT 0 CHECK (catalog_revision >= 0)
);

INSERT INTO catalog_state (id) VALUES (1);
