\set
ON_ERROR_STOP on
BEGIN;
INSERT INTO users
VALUES ('10000000-0000-0000-0000-000000000001', 'schema_test_a', 'test_hash', 'USER', now()),
       ('10000000-0000-0000-0000-000000000002', 'schema_test_b', 'test_hash', 'USER', now());
INSERT INTO user_profiles(user_id)
SELECT id
FROM users
WHERE login LIKE 'schema_test_%';
INSERT INTO ingredients(id, code, name, kcal_100g, protein_100g, fat_100g, carbs_100g, nutrition_source,
                        allergen_reviewed)
VALUES ('20000000-0000-0000-0000-000000000001', 'schema_ingredient', 'Тестовый продукт', 300, 10, 5, 50,
        'Контрольный пример, сырой съедобный продукт', true);
INSERT INTO ingredient_prices
VALUES ('30000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001', 60, 'RUB', '2026-01-01Z',
        'Тестовая цена', now());
INSERT INTO dishes(id, code)
VALUES ('40000000-0000-0000-0000-000000000001', 'schema_dish');
INSERT INTO dish_versions(id, dish_id, version_no, name, description, difficulty, cook_minutes, yield_grams,
                          default_portion_grams,
                          kcal_100g, protein_100g, fat_100g, carbs_100g, nutrition_basis, image_path, image_alt,
                          image_source, image_license)
VALUES ('50000000-0000-0000-0000-000000000001', '40000000-0000-0000-0000-000000000001', 1, 'Тестовый рецепт', 'Тест', 0,
        0, 800, 250,
        150, 5, 2.5, 25, 'Контрольный расчёт', '/test.svg', 'Тест', 'Тестовый ресурс', 'CC0');
INSERT INTO dish_ingredients
VALUES ('50000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001', 400);
INSERT INTO recipe_steps
VALUES ('50000000-0000-0000-0000-000000000001', 1, 'Смешать');
INSERT INTO dish_meal_types
VALUES ('50000000-0000-0000-0000-000000000001', 'BREAKFAST');
UPDATE dish_versions
SET state='PUBLISHED',
    published_at=now()
WHERE id = '50000000-0000-0000-0000-000000000001';

DO
$$
BEGIN
BEGIN
UPDATE ingredients
SET kcal_100g='NaN'
WHERE code = 'schema_ingredient';
RAISE
EXCEPTION 'NaN accepted';
EXCEPTION WHEN check_violation THEN NULL;
END;
BEGIN
UPDATE dish_versions
SET difficulty=6
WHERE id = '50000000-0000-0000-0000-000000000001';
RAISE
EXCEPTION 'Invalid difficulty accepted';
EXCEPTION WHEN check_violation THEN NULL;
END;
BEGIN
UPDATE dish_ingredients
SET grams=401
WHERE dish_version_id = '50000000-0000-0000-0000-000000000001';
RAISE
EXCEPTION 'Published ingredient mutated';
EXCEPTION WHEN check_violation THEN NULL;
END;
BEGIN
INSERT INTO users(id, login, password_hash)
VALUES (gen_random_uuid(), 'schema_test_a', 'test');
RAISE
EXCEPTION 'Duplicate login accepted';
EXCEPTION WHEN unique_violation THEN NULL;
END;
END $$;
INSERT INTO meal_plans(id, user_id, start_date, days_count, restrictions_revision, algorithm_version, seed, request_key,
                       request_hash)
VALUES ('60000000-0000-0000-0000-000000000001', '10000000-0000-0000-0000-000000000001', current_date, 1, 1, 'rules-v1',
        42, gen_random_uuid(), repeat('a', 64));
INSERT INTO meal_plan_items
VALUES ('70000000-0000-0000-0000-000000000001', '60000000-0000-0000-0000-000000000001', 1, 'BREAKFAST',
        '50000000-0000-0000-0000-000000000001', 250);
INSERT INTO plan_item_ingredients
VALUES ('70000000-0000-0000-0000-000000000001', '20000000-0000-0000-0000-000000000001', 'Тестовый продукт', 125, 60,
        '2026-01-01Z', 'Тестовая цена');
INSERT INTO ingredient_prices
VALUES ('30000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000001', 80, 'RUB', '2026-02-01Z',
        'Новая цена', now());
UPDATE ingredients
SET name='Новое имя'
WHERE code = 'schema_ingredient';
UPDATE dish_versions
SET state='RETIRED'
WHERE id = '50000000-0000-0000-0000-000000000001';
INSERT INTO dish_versions
SELECT (jsonb_populate_record(NULL::dish_versions,
                              to_jsonb(v) || jsonb_build_object('id', '50000000-0000-0000-0000-000000000002',
                                                                'version_no', 2, 'state', 'DRAFT', 'published_at',
                                                                NULL))).*
FROM dish_versions v
WHERE id='50000000-0000-0000-0000-000000000001';
INSERT INTO dish_ingredients
VALUES ('50000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000001', 400);
INSERT INTO recipe_steps
VALUES ('50000000-0000-0000-0000-000000000002', 1, 'Смешать по новой версии');
INSERT INTO dish_meal_types
VALUES ('50000000-0000-0000-0000-000000000002', 'BREAKFAST');
UPDATE dish_versions
SET state='PUBLISHED',
    published_at=now()
WHERE id = '50000000-0000-0000-0000-000000000002';
INSERT INTO meal_plans(id, user_id, start_date, days_count, restrictions_revision, algorithm_version, seed, request_key,
                       request_hash)
VALUES ('60000000-0000-0000-0000-000000000002', '10000000-0000-0000-0000-000000000002', current_date, 1, 1, 'rules-v1',
        43, gen_random_uuid(), repeat('b', 64));
INSERT INTO meal_plan_items
VALUES ('70000000-0000-0000-0000-000000000002', '60000000-0000-0000-0000-000000000002', 1, 'BREAKFAST',
        '50000000-0000-0000-0000-000000000002', 250);
INSERT INTO plan_item_ingredients
VALUES ('70000000-0000-0000-0000-000000000002', '20000000-0000-0000-0000-000000000001', 'Новое имя', 125, 80,
        '2026-02-01Z', 'Новая цена');
INSERT INTO user_dish_reactions(user_id, dish_id, reaction)
VALUES ('10000000-0000-0000-0000-000000000001', '40000000-0000-0000-0000-000000000001', 'LIKE');
INSERT INTO favorites(user_id, dish_id)
VALUES ('10000000-0000-0000-0000-000000000001', '40000000-0000-0000-0000-000000000001');
-- Service operations will perform these two statements in the same transaction.
UPDATE user_dish_reactions
SET reaction='SKIP'
WHERE user_id = '10000000-0000-0000-0000-000000000001';
DELETE
FROM favorites
WHERE user_id = '10000000-0000-0000-0000-000000000001';
INSERT INTO ingredient_allergens
VALUES ('20000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000002', 'MAY_CONTAIN');
INSERT INTO user_allergens
VALUES ('10000000-0000-0000-0000-000000000001', '00000000-0000-0000-0000-000000000002');
DO
$$ DECLARE
cost numeric; old_name
text;
BEGIN
SELECT sum(required_grams * price_100g / 100), min(ingredient_name)
INTO cost,old_name
FROM plan_item_ingredients
WHERE item_id = '70000000-0000-0000-0000-000000000001';
IF
cost <> 75 OR old_name <> 'Тестовый продукт' THEN RAISE EXCEPTION 'Historical snapshot changed';
END IF;
SELECT sum(required_grams * price_100g / 100)
INTO cost
FROM plan_item_ingredients
WHERE item_id = '70000000-0000-0000-0000-000000000002';
IF
cost <> 100 THEN RAISE EXCEPTION 'New snapshot did not use new price';
END IF;
 IF
NOT EXISTS (
  SELECT 1 FROM meal_plan_items mi JOIN dish_ingredients di ON di.dish_version_id=mi.dish_version_id
  JOIN ingredient_allergens ia ON ia.ingredient_id=di.ingredient_id
  JOIN user_allergens ua ON ua.allergen_id=ia.allergen_id
  WHERE mi.id='70000000-0000-0000-0000-000000000001' AND ua.user_id='10000000-0000-0000-0000-000000000001'
 ) THEN RAISE EXCEPTION 'Historical allergen conflict missing';
END IF;
BEGIN
DELETE
FROM dish_versions
WHERE id = '50000000-0000-0000-0000-000000000001';
RAISE
EXCEPTION 'Historical recipe deleted';
EXCEPTION WHEN check_violation THEN NULL;
END;
END $$;
DELETE
FROM users
WHERE login = 'schema_test_a';
DO
$$
BEGIN
 IF EXISTS (SELECT 1 FROM meal_plan_items WHERE id='70000000-0000-0000-0000-000000000001')
 OR EXISTS (SELECT 1 FROM plan_item_ingredients WHERE item_id='70000000-0000-0000-0000-000000000001')
 OR NOT EXISTS (SELECT 1 FROM users WHERE login='schema_test_b')
 OR NOT EXISTS (SELECT 1 FROM meal_plan_items WHERE id='70000000-0000-0000-0000-000000000002')
 OR NOT EXISTS (SELECT 1 FROM dishes WHERE code='schema_dish') THEN
  RAISE EXCEPTION 'Incorrect deletion cascade';
END IF;
END $$;
ROLLBACK;
\echo
Schema checks passed; fixture
rolled back.
