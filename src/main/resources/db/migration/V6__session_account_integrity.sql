-- Authenticated principals in this application are server-assigned user UUIDs.
-- Anonymous CSRF sessions have NULL principal_name and remain valid.
-- A concurrent login cannot recreate a dangling authenticated session after account deletion.
ALTER TABLE spring_session
    ADD COLUMN user_id uuid GENERATED ALWAYS AS (principal_name::uuid) STORED;
ALTER TABLE spring_session
    ADD CONSTRAINT spring_session_account_fk FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE;
CREATE INDEX spring_session_account_idx ON spring_session (user_id) WHERE user_id IS NOT NULL;
