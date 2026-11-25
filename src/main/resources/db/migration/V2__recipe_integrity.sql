CREATE FUNCTION protect_recipe_version() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
 IF
TG_OP = 'DELETE' THEN
  IF OLD.state <> 'DRAFT' THEN RAISE EXCEPTION 'Published recipe cannot be deleted' USING ERRCODE = '23514';
END IF;
RETURN OLD;
END IF;
 IF
OLD.state <> 'DRAFT' AND (
   (to_jsonb(NEW) - 'state') IS DISTINCT FROM (to_jsonb(OLD) - 'state')
   OR NOT (NEW.state = OLD.state OR (OLD.state = 'PUBLISHED' AND NEW.state = 'RETIRED'))
 ) THEN RAISE EXCEPTION 'Published recipe is immutable' USING ERRCODE = '23514';
END IF;
RETURN NEW;
END $$;
CREATE TRIGGER recipe_immutable
    BEFORE UPDATE OR
DELETE
ON dish_versions
 FOR EACH ROW EXECUTE FUNCTION protect_recipe_version();

CREATE FUNCTION protect_recipe_children() RETURNS trigger
    LANGUAGE plpgsql AS $$
DECLARE
version_state text;
BEGIN
 IF
TG_OP <> 'INSERT' THEN
SELECT state
INTO version_state
FROM dish_versions
WHERE id = OLD.dish_version_id FOR UPDATE;
IF
version_state <> 'DRAFT' THEN RAISE EXCEPTION 'Published recipe content is immutable' USING ERRCODE = '23514';
END IF;
END IF;
 IF
TG_OP <> 'DELETE' THEN
SELECT state
INTO version_state
FROM dish_versions
WHERE id = NEW.dish_version_id FOR UPDATE;
IF
version_state <> 'DRAFT' THEN RAISE EXCEPTION 'Published recipe content is immutable' USING ERRCODE = '23514';
END IF;
RETURN NEW;
END IF;
RETURN OLD;
END $$;
CREATE TRIGGER ingredients_immutable
    BEFORE INSERT OR
UPDATE OR
DELETE
ON dish_ingredients
    FOR EACH ROW EXECUTE FUNCTION protect_recipe_children();
CREATE TRIGGER steps_immutable
    BEFORE INSERT OR
UPDATE OR
DELETE
ON recipe_steps
    FOR EACH ROW EXECUTE FUNCTION protect_recipe_children();
CREATE TRIGGER meals_immutable
    BEFORE INSERT OR
UPDATE OR
DELETE
ON dish_meal_types
    FOR EACH ROW EXECUTE FUNCTION protect_recipe_children();
CREATE TRIGGER tags_immutable
    BEFORE INSERT OR
UPDATE OR
DELETE
ON dish_tags
    FOR EACH ROW EXECUTE FUNCTION protect_recipe_children();

CREATE FUNCTION validate_publication() RETURNS trigger
    LANGUAGE plpgsql AS $$
DECLARE
steps_count int; last_step
int;
BEGIN
 IF
NEW.state = 'PUBLISHED' AND (TG_OP = 'INSERT' OR OLD.state <> 'PUBLISHED') THEN
  IF NOT EXISTS (SELECT 1 FROM dish_ingredients WHERE dish_version_id = NEW.id)
   OR NOT EXISTS (SELECT 1 FROM dish_meal_types WHERE dish_version_id = NEW.id) THEN
   RAISE EXCEPTION 'Recipe requires ingredients and meal types' USING ERRCODE = '23514';
END IF;
SELECT count(*), max(step_no)
INTO steps_count, last_step
FROM recipe_steps
WHERE dish_version_id = NEW.id;
IF
steps_count = 0 OR steps_count <> last_step THEN
   RAISE EXCEPTION 'Recipe steps must be continuous from 1' USING ERRCODE = '23514';
END IF;
  IF
EXISTS (
   SELECT 1 FROM dish_ingredients di JOIN ingredients i ON i.id = di.ingredient_id
   WHERE di.dish_version_id = NEW.id AND (NOT i.active OR NOT i.allergen_reviewed OR NOT EXISTS (
    SELECT 1 FROM ingredient_prices p WHERE p.ingredient_id = i.id AND p.effective_at <= now()
   ))
  ) OR length(trim(NEW.nutrition_basis)) = 0 OR length(trim(NEW.image_path)) = 0
    OR length(trim(NEW.image_alt)) = 0 OR length(trim(NEW.image_source)) = 0 OR length(trim(NEW.image_license)) = 0 THEN
   RAISE EXCEPTION 'Incomplete publication data' USING ERRCODE = '23514';
END IF;
END IF;
RETURN NEW;
END $$;
CREATE TRIGGER publication_complete
    BEFORE INSERT OR
UPDATE ON dish_versions
    FOR EACH ROW EXECUTE FUNCTION validate_publication();
