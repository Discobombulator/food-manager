ALTER TABLE users ADD COLUMN discovery_revision bigint NOT NULL DEFAULT 0;

CREATE TABLE user_import_requests (
    user_id uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    request_key uuid NOT NULL,
    request_hash varchar(64) NOT NULL,
    report jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, request_key)
);
