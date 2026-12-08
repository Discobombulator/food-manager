-- Preserve local identities and their feed revision while removing the auth-era users table.
INSERT INTO user_profiles(user_id)
SELECT id FROM users
ON CONFLICT (user_id) DO NOTHING;

ALTER TABLE user_profiles
    ADD COLUMN discovery_revision bigint NOT NULL DEFAULT 0;

UPDATE user_profiles profile
SET discovery_revision = account.discovery_revision
FROM users account
WHERE account.id = profile.user_id;

-- Retarget every app-owned user reference before removing the old identity anchor.
DO $$
DECLARE
    fk record;
    new_definition text;
BEGIN
    FOR fk IN
        SELECT conrelid::regclass AS relation_name,
               conname AS constraint_name,
               pg_get_constraintdef(oid) AS definition
        FROM pg_constraint
        WHERE contype = 'f'
          AND confrelid = 'users'::regclass
          AND conrelid <> 'user_profiles'::regclass
    LOOP
        new_definition := replace(fk.definition, 'REFERENCES users (id)', 'REFERENCES user_profiles (user_id)');
        new_definition := replace(new_definition, 'REFERENCES users(id)', 'REFERENCES user_profiles(user_id)');
        IF new_definition = fk.definition THEN
            RAISE EXCEPTION 'Cannot retarget foreign key % on %: %', fk.constraint_name, fk.relation_name, fk.definition;
        END IF;
        EXECUTE format('ALTER TABLE %s DROP CONSTRAINT %I', fk.relation_name, fk.constraint_name);
        EXECUTE format('ALTER TABLE %s ADD CONSTRAINT %I %s', fk.relation_name, fk.constraint_name, new_definition);
    END LOOP;
END $$;

ALTER TABLE user_profiles DROP CONSTRAINT user_profiles_user_id_fkey;
DROP TABLE users;
