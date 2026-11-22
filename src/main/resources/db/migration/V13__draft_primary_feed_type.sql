ALTER TABLE dish_versions ADD COLUMN draft_primary_feed_type varchar(16) REFERENCES meal_types(code);
