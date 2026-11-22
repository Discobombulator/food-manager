CREATE FUNCTION validate_primary_feed_type() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    target_dish uuid;
    primary_type varchar(16);
BEGIN
    IF TG_TABLE_NAME = 'dishes' THEN
        target_dish := NEW.id;
    ELSE
        target_dish := NEW.dish_id;
    END IF;

    SELECT primary_feed_type INTO primary_type FROM dishes WHERE id = target_dish FOR UPDATE;
    -- Unclassified legacy dishes remain readable while the catalog is being reviewed.
    IF primary_type IS NOT NULL AND EXISTS (
        SELECT 1 FROM dish_versions v
        WHERE v.dish_id = target_dish AND v.state = 'PUBLISHED'
          AND NOT EXISTS (
              SELECT 1 FROM dish_meal_types mt
              WHERE mt.dish_version_id = v.id AND mt.meal_type = primary_type
          )
    ) THEN
        RAISE EXCEPTION 'Primary feed type must belong to the published recipe meal types'
            USING ERRCODE = '23514', CONSTRAINT = 'primary_feed_type_matches_publication';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER dish_primary_feed_type_valid
    AFTER UPDATE ON dishes
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    WHEN (OLD.primary_feed_type IS DISTINCT FROM NEW.primary_feed_type)
    EXECUTE FUNCTION validate_primary_feed_type();

CREATE CONSTRAINT TRIGGER published_primary_feed_type_valid
    AFTER INSERT OR UPDATE ON dish_versions
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW
    WHEN (NEW.state = 'PUBLISHED')
    EXECUTE FUNCTION validate_primary_feed_type();
