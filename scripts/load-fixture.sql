\set ON_ERROR_STOP on
-- Synthetic benchmark only. Run against a restored copy of the browser-test database.
DO $$ BEGIN IF current_database()<>'food_manager_load_test' THEN RAISE EXCEPTION 'Only food_manager_load_test is permitted'; END IF; END $$;
BEGIN;
CREATE TEMP TABLE seed_items AS SELECT i.* FROM meal_plan_items i WHERE i.plan_id=(SELECT id FROM meal_plans ORDER BY created_at LIMIT 1) AND i.day_index=1;
CREATE TEMP TABLE seed_snapshots AS SELECT s.* FROM plan_item_ingredients s JOIN seed_items i ON i.id=s.item_id;
CREATE TEMP TABLE seed_hash AS SELECT password_hash FROM users WHERE login LIKE 'browser_%' LIMIT 1;
DO $$ BEGIN IF (SELECT count(*) FROM seed_items)<>4 OR NOT EXISTS(SELECT 1 FROM seed_hash) THEN RAISE EXCEPTION 'Restore a browser fixture first'; END IF; END $$;
TRUNCATE users CASCADE;
TRUNCATE spring_session CASCADE;
CREATE TEMP TABLE seed_versions AS SELECT v.id FROM dish_versions v JOIN dishes d ON d.id=v.dish_id WHERE v.state='PUBLISHED' AND d.active ORDER BY v.id;
DO $$ BEGIN IF (SELECT count(*) FROM seed_versions) NOT BETWEEN 1 AND 100 THEN RAISE EXCEPTION 'Expected 1..100 active source recipes'; END IF; END $$;
CREATE TEMP TABLE clones AS SELECT n,gen_random_uuid() AS dish_id,gen_random_uuid() AS version_id,
 (SELECT id FROM seed_versions ORDER BY id OFFSET ((n-1)%(SELECT count(*) FROM seed_versions)) LIMIT 1) AS source_id
 FROM generate_series(1,100-(SELECT count(*)::integer FROM seed_versions)) n;
INSERT INTO dishes(id,code) SELECT dish_id,'load_dish_'||n FROM clones;
INSERT INTO dish_versions SELECT (jsonb_populate_record(NULL::dish_versions,to_jsonb(v)||jsonb_build_object(
 'id',c.version_id,'dish_id',c.dish_id,'version_no',1,'state','DRAFT','published_at',NULL,'name','Синтетическое блюдо '||c.n))).*
 FROM clones c JOIN dish_versions v ON v.id=c.source_id;
INSERT INTO dish_ingredients SELECT c.version_id,i.ingredient_id,i.grams FROM clones c JOIN dish_ingredients i ON i.dish_version_id=c.source_id;
INSERT INTO recipe_steps SELECT c.version_id,i.step_no,i.instruction FROM clones c JOIN recipe_steps i ON i.dish_version_id=c.source_id;
INSERT INTO dish_meal_types SELECT c.version_id,i.meal_type FROM clones c JOIN dish_meal_types i ON i.dish_version_id=c.source_id;
INSERT INTO dish_tags SELECT c.version_id,i.tag_id FROM clones c JOIN dish_tags i ON i.dish_version_id=c.source_id;
UPDATE dish_versions SET state='PUBLISHED',published_at=now() WHERE id IN (SELECT version_id FROM clones);
CREATE TEMP TABLE load_users AS SELECT n,gen_random_uuid() AS id FROM generate_series(1,1000) n;
INSERT INTO users(id,login,password_hash) SELECT u.id,'load_user_'||u.n,h.password_hash FROM load_users u CROSS JOIN seed_hash h;
INSERT INTO user_profiles(user_id,name,onboarding_completed) SELECT id,'Синтетический пользователь '||n,true FROM load_users;
-- Keep an unreviewed page: an empty feed cannot validate delivery of recipe cards.
INSERT INTO user_dish_reactions(user_id,dish_id,reaction)
SELECT u.id,d.id,'LIKE' FROM load_users u CROSS JOIN dishes d
WHERE d.active AND d.id NOT IN (SELECT id FROM dishes WHERE active ORDER BY id LIMIT 20);
CREATE TEMP TABLE load_plans AS SELECT series.n,gen_random_uuid() AS id,(SELECT id FROM load_users WHERE load_users.n=((series.n-1)%1000)+1) AS user_id FROM generate_series(1,10000) AS series(n);
INSERT INTO meal_plans(id,user_id,start_date,days_count,state,restrictions_revision,algorithm_version,seed,request_key,request_hash)
 SELECT id,user_id,current_date,1,'SAVED',1,'rules-v1',n,gen_random_uuid(),repeat('c',64) FROM load_plans;
CREATE TEMP TABLE load_items AS SELECT gen_random_uuid() AS id,p.id AS plan_id,s.id AS seed_id,s.meal_type,s.dish_version_id,s.portion_grams FROM load_plans p CROSS JOIN seed_items s;
INSERT INTO meal_plan_items(id,plan_id,day_index,meal_type,dish_version_id,portion_grams) SELECT id,plan_id,1,meal_type,dish_version_id,portion_grams FROM load_items;
INSERT INTO plan_item_ingredients SELECT i.id,s.ingredient_id,s.ingredient_name,s.required_grams,s.price_100g,s.price_effective_at,s.price_source FROM load_items i JOIN seed_snapshots s ON s.item_id=i.seed_id;
COMMIT;
ANALYZE users,user_profiles,user_dish_reactions,meal_plans,meal_plan_items,plan_item_ingredients,dishes,dish_versions,dish_ingredients,ingredient_prices;
SELECT (SELECT count(*) FROM dish_versions WHERE state='PUBLISHED') AS published,
 (SELECT count(*) FROM users) AS users,(SELECT count(*) FROM meal_plans) AS plans;
