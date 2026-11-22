ALTER TABLE dish_versions ADD COLUMN lock_version bigint NOT NULL DEFAULT 0 CHECK (lock_version >= 0);
