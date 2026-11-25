-- Finite numeric domains prevent PostgreSQL NaN from passing nonnegative checks.
CREATE DOMAIN money_amount AS numeric(14, 4) CHECK (VALUE >= 0 AND VALUE < 'Infinity':: numeric);
CREATE DOMAIN positive_mass AS numeric(12, 3) CHECK (VALUE > 0 AND VALUE < 'Infinity':: numeric);
CREATE DOMAIN nutrition_amount AS numeric(12, 4) CHECK (VALUE >= 0 AND VALUE < 'Infinity':: numeric);

CREATE TABLE users
(
    id            uuid PRIMARY KEY,
    login         varchar(32)  NOT NULL UNIQUE,
    password_hash varchar(255) NOT NULL,
    role          varchar(16)  NOT NULL DEFAULT 'USER',
    created_at    timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT users_login_format CHECK (login ~ '^[a-z0-9_]{3,32}$'
) ,
 CONSTRAINT users_role CHECK (role IN ('USER','OPERATOR'))
);
CREATE TABLE user_profiles
(
    user_id               uuid PRIMARY KEY REFERENCES users ON DELETE CASCADE,
    name                  varchar(80) NOT NULL DEFAULT '',
    height_cm             numeric(5, 1),
    weight_kg             numeric(6, 2),
    onboarding_completed  boolean     NOT NULL DEFAULT false,
    restrictions_revision bigint      NOT NULL DEFAULT 1 CHECK (restrictions_revision >= 1),
    updated_at            timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT profile_height CHECK (height_cm BETWEEN 50 AND 260),
    CONSTRAINT profile_weight CHECK (weight_kg BETWEEN 10 AND 500),
    CONSTRAINT completed_profile_name CHECK (NOT onboarding_completed OR length(trim(name)) > 0)
);
CREATE TABLE allergens
(
    id   uuid PRIMARY KEY,
    code varchar(64)  NOT NULL UNIQUE,
    name varchar(120) NOT NULL
);
CREATE TABLE tags
(
    id       uuid PRIMARY KEY,
    code     varchar(64)  NOT NULL UNIQUE,
    name     varchar(120) NOT NULL,
    category varchar(32)  NOT NULL
);
CREATE TABLE ingredients
(
    id                uuid PRIMARY KEY,
    code              varchar(64)      NOT NULL UNIQUE,
    name              varchar(160)     NOT NULL,
    kcal_100g         nutrition_amount NOT NULL,
    protein_100g      nutrition_amount NOT NULL CHECK (protein_100g <= 100),
    fat_100g          nutrition_amount NOT NULL CHECK (fat_100g <= 100),
    carbs_100g        nutrition_amount NOT NULL CHECK (carbs_100g <= 100),
    nutrition_source  text             NOT NULL CHECK (length(trim(nutrition_source)) > 0),
    allergen_reviewed boolean          NOT NULL DEFAULT false,
    active            boolean          NOT NULL DEFAULT true,
    updated_at        timestamptz      NOT NULL DEFAULT now()
);
CREATE TABLE user_allergens
(
    user_id     uuid REFERENCES users ON DELETE CASCADE,
    allergen_id uuid REFERENCES allergens ON DELETE RESTRICT,
    PRIMARY KEY (user_id, allergen_id)
);
CREATE TABLE user_excluded_ingredients
(
    user_id       uuid REFERENCES users ON DELETE CASCADE,
    ingredient_id uuid REFERENCES ingredients ON DELETE RESTRICT,
    PRIMARY KEY (user_id, ingredient_id)
);
CREATE TABLE user_preferences
(
    user_id uuid REFERENCES users ON DELETE CASCADE,
    tag_id  uuid REFERENCES tags ON DELETE RESTRICT,
    PRIMARY KEY (user_id, tag_id)
);
CREATE TABLE ingredient_allergens
(
    ingredient_id uuid REFERENCES ingredients ON DELETE RESTRICT,
    allergen_id   uuid REFERENCES allergens ON DELETE RESTRICT,
    presence      varchar(16) NOT NULL CHECK (presence IN ('CONTAINS', 'MAY_CONTAIN')),
    PRIMARY KEY (ingredient_id, allergen_id)
);
CREATE TABLE ingredient_prices
(
    id            uuid PRIMARY KEY,
    ingredient_id uuid         NOT NULL REFERENCES ingredients ON DELETE RESTRICT,
    price_100g    money_amount NOT NULL,
    currency      char(3)      NOT NULL CHECK (currency = 'RUB'),
    effective_at  timestamptz  NOT NULL,
    source        text         NOT NULL CHECK (length(trim(source)) > 0),
    created_at    timestamptz  NOT NULL DEFAULT now(),
    UNIQUE (ingredient_id, effective_at)
);
CREATE TABLE dishes
(
    id         uuid PRIMARY KEY,
    code       varchar(64) NOT NULL UNIQUE,
    active     boolean     NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE dish_versions
(
    id                    uuid PRIMARY KEY,
    dish_id               uuid             NOT NULL REFERENCES dishes ON DELETE RESTRICT,
    version_no            int              NOT NULL DEFAULT 1 CHECK (version_no > 0),
    state                 varchar(16)      NOT NULL DEFAULT 'DRAFT' CHECK (state IN ('DRAFT', 'PUBLISHED', 'RETIRED')),
    name                  varchar(160)     NOT NULL CHECK (length(trim(name)) > 0),
    description           text             NOT NULL,
    difficulty            smallint         NOT NULL CHECK (difficulty BETWEEN 0 AND 5),
    cook_minutes          int              NOT NULL CHECK (cook_minutes >= 0),
    yield_grams           positive_mass    NOT NULL,
    default_portion_grams positive_mass    NOT NULL CHECK (default_portion_grams BETWEEN 1 AND 2000),
    kcal_100g             nutrition_amount NOT NULL,
    protein_100g          nutrition_amount NOT NULL CHECK (protein_100g <= 100),
    fat_100g              nutrition_amount NOT NULL CHECK (fat_100g <= 100),
    carbs_100g            nutrition_amount NOT NULL CHECK (carbs_100g <= 100),
    nutrition_basis       text             NOT NULL,
    image_path            text             NOT NULL,
    image_alt             text             NOT NULL,
    image_source          text             NOT NULL,
    image_license         text             NOT NULL,
    published_at          timestamptz,
    UNIQUE (dish_id, version_no),
    CONSTRAINT publication_timestamp CHECK (state = 'DRAFT' OR published_at IS NOT NULL)
);
CREATE UNIQUE INDEX one_published_version ON dish_versions (dish_id) WHERE state = 'PUBLISHED';
CREATE TABLE dish_ingredients
(
    dish_version_id uuid REFERENCES dish_versions ON DELETE RESTRICT,
    ingredient_id   uuid REFERENCES ingredients ON DELETE RESTRICT,
    grams           positive_mass NOT NULL,
    PRIMARY KEY (dish_version_id, ingredient_id)
);
CREATE TABLE recipe_steps
(
    dish_version_id uuid REFERENCES dish_versions ON DELETE RESTRICT,
    step_no         int CHECK (step_no > 0),
    instruction     text NOT NULL CHECK (length(trim(instruction)) > 0),
    PRIMARY KEY (dish_version_id, step_no)
);
CREATE TABLE meal_types
(
    code       varchar(16) PRIMARY KEY,
    name       varchar(40) NOT NULL,
    sort_order smallint    NOT NULL UNIQUE,
    CHECK (code IN ('BREAKFAST', 'LUNCH', 'SNACK', 'DINNER'))
);
INSERT INTO meal_types
VALUES ('BREAKFAST', 'Завтрак', 1),
       ('LUNCH', 'Обед', 2),
       ('SNACK', 'Перекус', 3),
       ('DINNER', 'Ужин', 4);
CREATE TABLE dish_meal_types
(
    dish_version_id uuid REFERENCES dish_versions ON DELETE RESTRICT,
    meal_type       varchar(16) REFERENCES meal_types ON DELETE RESTRICT,
    PRIMARY KEY (dish_version_id, meal_type)
);
CREATE TABLE dish_tags
(
    dish_version_id uuid REFERENCES dish_versions ON DELETE RESTRICT,
    tag_id          uuid REFERENCES tags ON DELETE RESTRICT,
    PRIMARY KEY (dish_version_id, tag_id)
);
CREATE TABLE user_dish_reactions
(
    user_id    uuid REFERENCES users ON DELETE CASCADE,
    dish_id    uuid REFERENCES dishes ON DELETE RESTRICT,
    reaction   varchar(8)  NOT NULL CHECK (reaction IN ('LIKE', 'SKIP')),
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, dish_id)
);
CREATE TABLE favorites
(
    user_id    uuid REFERENCES users ON DELETE CASCADE,
    dish_id    uuid REFERENCES dishes ON DELETE RESTRICT,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (user_id, dish_id)
);
CREATE TABLE meal_plans
(
    id                    uuid PRIMARY KEY,
    user_id               uuid        NOT NULL REFERENCES users ON DELETE CASCADE,
    start_date            date        NOT NULL,
    days_count            smallint    NOT NULL CHECK (days_count BETWEEN 1 AND 7),
    state                 varchar(8)  NOT NULL DEFAULT 'DRAFT' CHECK (state IN ('DRAFT', 'SAVED')),
    revision              bigint      NOT NULL DEFAULT 1 CHECK (revision >= 1),
    restrictions_revision bigint      NOT NULL CHECK (restrictions_revision >= 1),
    algorithm_version     varchar(24) NOT NULL,
    seed                  bigint      NOT NULL,
    request_key           uuid        NOT NULL,
    request_hash          char(64)    NOT NULL CHECK (request_hash ~ '^[a-f0-9]{64}$'
) ,
 created_at timestamptz NOT NULL DEFAULT now(), updated_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE (user_id, request_key)
);
CREATE TABLE meal_plan_items
(
    id              uuid PRIMARY KEY,
    plan_id         uuid          NOT NULL REFERENCES meal_plans ON DELETE CASCADE,
    day_index       smallint      NOT NULL CHECK (day_index BETWEEN 1 AND 7),
    meal_type       varchar(16)   NOT NULL REFERENCES meal_types ON DELETE RESTRICT,
    dish_version_id uuid          NOT NULL REFERENCES dish_versions ON DELETE RESTRICT,
    portion_grams   positive_mass NOT NULL CHECK (portion_grams BETWEEN 1 AND 2000),
    UNIQUE (plan_id, day_index, meal_type)
);
CREATE TABLE plan_item_ingredients
(
    item_id            uuid REFERENCES meal_plan_items ON DELETE CASCADE,
    ingredient_id      uuid REFERENCES ingredients ON DELETE RESTRICT,
    ingredient_name    varchar(160)  NOT NULL,
    required_grams     positive_mass NOT NULL,
    price_100g         money_amount  NOT NULL,
    price_effective_at timestamptz   NOT NULL,
    price_source       text          NOT NULL,
    PRIMARY KEY (item_id, ingredient_id)
);
-- UNIQUE(ingredient_id,effective_at) supports backward scans for the latest price.
CREATE INDEX ingredient_allergen_lookup ON ingredient_allergens (allergen_id, ingredient_id);
CREATE INDEX ingredient_dishes ON dish_ingredients (ingredient_id, dish_version_id);
CREATE INDEX meal_type_dishes ON dish_meal_types (meal_type, dish_version_id);
CREATE INDEX tag_dishes ON dish_tags (tag_id, dish_version_id);
CREATE INDEX reactions_personal ON user_dish_reactions (user_id, reaction, updated_at DESC);
CREATE INDEX favorites_personal ON favorites (user_id, created_at DESC);
CREATE INDEX plans_personal ON meal_plans (user_id, created_at DESC, id);
CREATE INDEX items_version ON meal_plan_items (dish_version_id);
CREATE INDEX snapshots_ingredient ON plan_item_ingredients (ingredient_id);
