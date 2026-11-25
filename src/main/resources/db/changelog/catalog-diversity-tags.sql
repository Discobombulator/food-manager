INSERT INTO tags(id, code, name, category)
SELECT md5('catalog-group:' || code)::uuid, code, name, 'CATALOG_GROUP'
FROM (VALUES
    ('catalog_soup', 'Супы'),
    ('catalog_vegetable', 'Овощные блюда'),
    ('catalog_legume', 'Бобовые блюда'),
    ('catalog_grain', 'Каши и крупы'),
    ('catalog_egg', 'Блюда из яиц'),
    ('catalog_meat', 'Мясные блюда'),
    ('catalog_fish', 'Рыбные блюда'),
    ('catalog_dairy', 'Творожные и молочные блюда'),
    ('catalog_fruit', 'Фруктовые блюда и напитки'),
    ('catalog_poultry', 'Блюда из птицы'),
    ('catalog_sandwich', 'Бутерброды'),
    ('catalog_baking', 'Выпечка')
) AS groups(code, name)
ON CONFLICT (code) DO NOTHING;
