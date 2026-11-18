CREATE TABLE catalog_imports
(
    content_hash  char(64) PRIMARY KEY,
    demonstration boolean     NOT NULL,
    imported_at   timestamptz NOT NULL DEFAULT now()
);
