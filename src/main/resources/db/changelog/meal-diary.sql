CREATE TABLE meal_diary_entries
(
    item_id         uuid PRIMARY KEY REFERENCES meal_plan_items ON DELETE CASCADE,
    dish_version_id uuid NOT NULL REFERENCES dish_versions ON DELETE RESTRICT,
    grams           integer NOT NULL CHECK (grams BETWEEN 1 AND 2000)
);
