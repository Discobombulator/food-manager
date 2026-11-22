ALTER TABLE dishes ADD COLUMN primary_feed_type varchar(16) REFERENCES meal_types(code);

-- Unambiguous existing recipes can be classified without editorial input.
UPDATE dishes d SET primary_feed_type = single_type.meal_type
FROM (
    SELECT v.dish_id, min(m.meal_type) AS meal_type
    FROM dish_versions v
    JOIN dish_meal_types m ON m.dish_version_id = v.id
    WHERE v.state = 'PUBLISHED'
    GROUP BY v.dish_id HAVING count(*) = 1
) single_type
WHERE d.id = single_type.dish_id;
