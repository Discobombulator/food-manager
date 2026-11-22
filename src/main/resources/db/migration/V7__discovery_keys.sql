-- The upper bound leaves two bits for the reaction in an unsigned 32-bit word.
ALTER TABLE dishes
    ADD COLUMN discovery_key bigint GENERATED ALWAYS AS IDENTITY
        (MINVALUE 1 MAXVALUE 1073741823 NO CYCLE),
    ADD CONSTRAINT dishes_discovery_key_unique UNIQUE (discovery_key),
    ADD CONSTRAINT dishes_discovery_key_range
        CHECK (discovery_key BETWEEN 1 AND 1073741823);

CREATE FUNCTION prevent_discovery_key_update() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.discovery_key IS DISTINCT FROM OLD.discovery_key THEN
        RAISE EXCEPTION 'A dish discovery key cannot change';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER dishes_discovery_key_immutable
    BEFORE UPDATE OF discovery_key ON dishes
    FOR EACH ROW EXECUTE FUNCTION prevent_discovery_key_update();
