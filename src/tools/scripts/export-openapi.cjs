// Declarative API contract. Run `node src/tools/scripts/export-openapi.cjs` after a contract change.
const fs = require('node:fs');
const str = {type: 'string'}, uuid = {...str, format: 'uuid'}, decimal = {...str, pattern: '^-?[0-9]+(\\.[0-9]+)?$'};
const arr = items => ({type: 'array', items});
const ref = name => ({$ref: '#/components/schemas/' + name});
const object = (properties, required = Object.keys(properties)) => ({type: 'object', required, properties});
const nullable = schema => ({...schema, nullable: true});
const count = {type: 'integer', minimum: 0};
const revision = {...count, format: 'int64'};
const meal = {...str, enum: ['BREAKFAST', 'LUNCH', 'SNACK', 'DINNER']};
const discoveryKey = {...count, minimum: 1, maximum: 1073741823};
const schemas = {
    Error: object({
        code: str,
        message: str,
        fieldErrors: {type: 'object', additionalProperties: str},
        details: {type: 'object'},
        traceId: uuid
    }),
    Nutrition: object({kcal: decimal, protein: decimal, fat: decimal, carbs: decimal}),
    SessionStatus: {type: 'object', required: ['mode'], properties: {
        mode: {type: 'string', enum: ['GUEST', 'USER']}, onboardingCompleted: {type: 'boolean'}
    }},
    Csrf: object({csrfToken: str, headerName: str}),
    Credentials: object({
        email: {...str, format: 'email', maxLength: 254},
        password: {...str, minLength: 12, maxLength: 128, format: 'password'}
    }),
    Account: object({id: uuid, name: str, onboardingCompleted: {type: 'boolean'}}),
    ProfileDetails: object({
        name: {...str, minLength: 1, maxLength: 80},
        heightCm: nullable(decimal),
        weightKg: nullable(decimal)
    }, ['name']),
    FoodSettings: object({
        allergenIds: arr(uuid),
        excludedIngredientIds: arr(uuid),
        preferenceTagIds: arr(uuid),
        onboardingCompleted: {type: 'boolean'}
    }),
    Reference: object({id: uuid, code: str, name: str}),
    Reaction: object({reaction: {...str, enum: ['LIKE', 'SKIP']}}),
    Decision: object({reaction: nullable(str), favorite: {type: 'boolean'}}),
    Eligibility: object({eligible: {type: 'boolean'}, reasons: arr(str)}),
    RecipeIngredient: object({
        id: uuid,
        name: str,
        grams: decimal,
        price100g: nullable(decimal),
        priceDate: nullable({...str, format: 'date-time'}),
        priceSource: nullable(str),
        active: {type: 'boolean'},
        reviewed: {type: 'boolean'},
        allergens: arr(uuid)
    }),
    Snapshot: object({
        ingredientId: uuid,
        name: str,
        requiredGrams: decimal,
        price100g: decimal,
        priceEffectiveAt: {...str, format: 'date-time'},
        priceSource: str
    }),
    Generate: object({startDate: {...str, format: 'date'}, daysCount: {type: 'integer', minimum: 1, maximum: 7}}),
    Revision: object({expectedRevision: {type: 'integer', minimum: 1, format: 'int64'}}),
    Patch: {
        ...object({
            expectedRevision: {type: 'integer', minimum: 1, format: 'int64'},
            portionGrams: decimal,
            dishId: uuid
        }, ['expectedRevision']),
        oneOf: [{required: ['portionGrams'], not: {required: ['dishId']}}, {
            required: ['dishId'],
            not: {required: ['portionGrams']}
        }]
    },
    Plan: object({
        id: uuid,
        startDate: {...str, format: 'date'},
        daysCount: {type: 'integer', minimum: 1, maximum: 7},
        state: {...str, enum: ['DRAFT', 'SAVED']},
        revision: {type: 'integer', format: 'int64'},
        restrictionsRevision: {type: 'integer', format: 'int64'},
        algorithmVersion: str,
        seed: {type: 'integer', format: 'int64'}
    }),
    Totals: object({nutrition: ref('Nutrition'), cost: decimal}),
    Readiness: object({
        candidateCounts: {type: 'object', additionalProperties: {type: 'integer'}},
        missingMealTypes: arr(str),
        canGenerate: {type: 'boolean'}
    }),
    ShoppingItem: object({
        ingredientId: uuid,
        name: str,
        grams: decimal,
        cost: decimal,
        priceDates: arr({...str, format: 'date-time'})
    }),
};
schemas.Profile = object({
    ...schemas.Account.properties, ...schemas.ProfileDetails.properties, ...schemas.FoodSettings.properties,
    restrictionsRevision: {type: 'integer', format: 'int64'}
});
schemas.Profile.properties.name = str; // Empty until onboarding is complete.
schemas.SettingsResult = object({
    ...schemas.Profile.properties,
    affectedSavedPlans: {
        type: 'integer',
        format: 'int64',
        minimum: 0,
        description: 'Число собственных SAVED-меню, чьи ингредиенты затронуты добавленными/снятыми аллергенами или исключениями. Повтор и изменение только предпочтений возвращают 0.'
    }
});
schemas.Dish = object({
    id: uuid,
    versionId: uuid,
    name: str,
    description: str,
    difficulty: {type: 'integer', minimum: 0, maximum: 5},
    cookMinutes: {type: 'integer'},
    yieldGrams: decimal,
    defaultPortionGrams: decimal,
    nutrition100g: ref('Nutrition'),
    cost100g: nullable(decimal),
    imagePath: str,
    imageAlt: str,
    mealTypes: arr(str),
    reaction: nullable(str),
    favorite: {type: 'boolean'},
    eligibility: ref('Eligibility'),
    ingredients: arr(ref('RecipeIngredient')),
    steps: arr(str),
    nutritionBasis: str,
    discoveryKey: nullable(discoveryKey),
    primaryFeedType: nullable(meal),
    cursorAfter: nullable(str),
    allergens: arr(object({name: str, presence: {...str, enum: ['CONTAINS', 'MAY_CONTAIN']}}))
});
schemas.GuestReaction = object({discoveryKey, state: {...count, enum: [1, 2, 3]}});
schemas.GuestImport = object({
    requestKey: uuid,
    expiresAt: {...revision, minimum: 1, description: 'Срок действия, Unix-секунды'},
    reactions: {...arr(ref('GuestReaction')), minItems: 1, maxItems: 512, deprecated: true},
    packedReactions: {...arr({type: 'integer', minimum: 5, maximum: 4294967295}), minItems: 1, maxItems: 512}
}, ['requestKey', 'expiresAt']);
schemas.GuestImport.oneOf = [{required: ['packedReactions']}, {required: ['reactions']}];
schemas.GuestImportReport = object({
    added: count, existing: count, rejected: count,
    reasons: object({unknown: count, inactive: count, ineligible: count})
});
const feedRequest = {
    cursor: nullable(str), limit: {...count, minimum: 1, maximum: 50, default: 20},
    lastDisplayedType: nullable(meal)
};
schemas.FeedRequest = object({
    ...feedRequest, seed: {...str, pattern: '^[0-9a-f]{32}$'}, guestExpiresAt: {...revision, minimum: 1},
    reactions: {...arr(ref('GuestReaction')), maxItems: 512, deprecated: true},
    packedReactions: {...arr({type: 'integer', minimum: 5, maximum: 4294967295}), maxItems: 512}
}, []);
const feedResponse = {
    algorithmVersion: str, catalogRevision: revision, nextCursor: nullable(str), resumeCursor: str,
    availableTypes: arr(meal), exhausted: {type: 'boolean'}, emptyReason: nullable(str)
};
schemas.AccountFeed = object({
    ...feedResponse, mode: {...str, enum: ['account']}, items: arr(ref('Dish')),
    restrictionsRevision: revision, discoveryRevision: revision
});
schemas.GuestFeed = object({
    ...feedResponse, mode: {...str, enum: ['guest']},
    items: arr(object({discoveryKey, primaryFeedType: meal, dish: ref('Dish'), cursorAfter: str}))
});
const catalogCode = {...str, pattern: '^[a-z0-9_]{1,64}$'};
const bool = {type: 'boolean'};
const inputDecimal = {oneOf: [decimal, {type: 'number'}]};
const allergenPresence = {...str, enum: ['CONTAINS', 'MAY_CONTAIN']};
const dateTime = {...str, format: 'date-time'};
const nutritionInput = Object.fromEntries(['kcal', 'protein', 'fat', 'carbs'].map(key => [key, inputDecimal]));
schemas.DraftRecipe = object({
    name: {...str, minLength: 1, maxLength: 160},
    description: {...str, maxLength: 10000},
    difficulty: {...count, maximum: 5}, cookMinutes: count,
    yieldGrams: inputDecimal, portionGrams: inputDecimal, ...nutritionInput,
    nutritionBasis: {...str, maxLength: 4000},
    imagePath: {...str, maxLength: 500}, imageAlt: {...str, maxLength: 500},
    imageSource: {...str, maxLength: 2000}, imageLicense: {...str, maxLength: 500},
    mealTypes: {...arr(meal), minItems: 1, uniqueItems: true},
    primaryFeedType: meal,
    ingredients: {...arr(object({ingredientId: uuid, grams: inputDecimal})), minItems: 1, maxItems: 100},
    steps: {...arr({...str, minLength: 1, maxLength: 4000}), minItems: 1, maxItems: 100},
    tagIds: {...arr(uuid), maxItems: 100, uniqueItems: true}
});
schemas.DishVersion = object({
    id: uuid, versionNo: {...count, minimum: 1}, name: str,
    state: {...str, enum: ['DRAFT', 'PUBLISHED', 'RETIRED']}, lockVersion: revision
});
schemas.DraftCreated = object({dishId: uuid, version: ref('DishVersion')});
schemas.AdminDish = object({
    dish: object({id: uuid, code: catalogCode, active: bool, primaryFeedType: nullable(meal)}),
    versions: arr(ref('DishVersion'))
});
const ingredientFields = {
    name: {...str, minLength: 1, maxLength: 160}, ...nutritionInput,
    nutritionSource: {...str, minLength: 1, maxLength: 4000}, allergenReviewed: bool, active: bool
};
schemas.IngredientFields = object({
    ...ingredientFields, allergens: {type: 'object', additionalProperties: allergenPresence, maxProperties: 100}
});
schemas.IngredientPriceInput = object({amount: inputDecimal, effectiveAt: dateTime, source: {...str, minLength: 1, maxLength: 4000}});
schemas.AdminIngredient = object({
    ingredient: object({...ingredientFields, ...schemas.Nutrition.properties, id: uuid, code: catalogCode}),
    allergens: arr(object({code: str, presence: allergenPresence})),
    prices: arr(object({amount: decimal, effectiveAt: dateTime, source: str}))
});
schemas.Item = object({
    id: uuid,
    dayIndex: {type: 'integer'},
    mealType: str,
    dishId: uuid,
    versionId: uuid,
    name: str,
    imagePath: str,
    portionGrams: decimal,
    nutrition100g: ref('Nutrition'),
    nutrition: ref('Nutrition'),
    cost: decimal,
    ingredients: arr(ref('Snapshot')),
    repeated: {type: 'boolean'},
    conflicts: arr(str)
});
schemas.PlanView = object({
    plan: ref('Plan'),
    items: arr(ref('Item')),
    dayTotals: {type: 'object', additionalProperties: ref('Totals')},
    totals: ref('Totals'),
    warnings: arr(str),
    hasConflicts: {type: 'boolean'}
});
schemas.Shopping = object({
    items: arr(ref('ShoppingItem')),
    totalCost: decimal,
    warnings: arr(str),
    hasConflicts: {type: 'boolean'}
});
for (const name of ['Dish', 'Plan', 'Reference']) schemas[name + 'Page'] = object({
    items: arr(ref(name)),
    nextCursor: nullable(str),
    restrictionsRevision: {type: 'integer', format: 'int64'},
    emptyReason: nullable(str)
});
const paths = {};
const json = schema => ({'application/json': {schema}});
const page = [{name: 'cursor', in: 'query', schema: str}, {
    name: 'limit',
    in: 'query',
    schema: {type: 'integer', default: 20, minimum: 1, maximum: 50}
}];

function endpoint(method, path, summary, result, request, status = '200', parameters = [], guest = false) {
    const params = [...parameters];
    for (const match of path.matchAll(/\{(\w+)\}/g)) params.push({
        name: match[1],
        in: 'path',
        required: true,
        schema: uuid
    });
    if (method !== 'get') params.push({
        name: 'X-CSRF-TOKEN',
        in: 'header',
        required: true,
        schema: str,
        description: 'Получить через /auth/csrf; обновить после входа/выхода.'
    });
    const op = {
        summary,
        operationId: method + path.replace(/[^a-z0-9]/gi, '_'),
        parameters: params,
        responses: {
            [status]: {description: status === '204' ? 'Удалено / сеанс завершён' : 'Успешно', ...(result ? {content: json(ref(result))} : {})},
            default: {description: 'Ошибка с code и traceId', content: json(ref('Error'))}
        }
    };
    if (guest) op.security = [];
    if (request) op.requestBody = {required: true, content: json(typeof request === 'string' ? ref(request) : request)};
    (paths[path] ||= {})[method] = op;
    return op;
}

endpoint('get', '/auth/status', 'Проверить состояние сессии', 'SessionStatus', null, '200', [], true);
endpoint('get', '/auth/csrf', 'Получить CSRF-токен', 'Csrf', null, '200', [], true);
const discovery = endpoint('post', '/discovery/feed', 'Страница гостевой ленты или ленты аккаунта', null, 'FeedRequest', '200', [], true);
discovery.security = [{session: []}, {}];
discovery.parameters = [];
discovery.description = 'Тело запроса ограничено 16 КиБ. Для гостя обязательны seed и guestExpiresAt в Unix-секундах. packedReactions содержит discoveryKey × 4 + state и передаётся без reactions. Для аккаунта реакции читаются из БД. resumeCursor перечитывает ту же позицию, cursorAfter продолжает после конкретной карточки. lastDisplayedType учитывается при новом обходе.';
discovery.responses['200'].content = json({oneOf: [ref('GuestFeed'), ref('AccountFeed')]});
for (const [status, message] of [['413', 'Превышен предел 16 КиБ'], ['409', 'FEED_CHANGED: лента изменилась, начать новый обход'], ['410', 'GUEST_STATE_EXPIRED: срок гостевого выбора истёк'], ['429', 'Превышен лимит гостевых запросов']])
    discovery.responses[status] = {description: message, content: json(ref('Error'))};
endpoint('get', '/discovery/dishes/{id}', 'Прочитать опубликованный рецепт с учётом ограничений профиля', 'Dish', null, '200', [], true);
const guestImport = endpoint('post', '/me/discovery/import-guest', 'Перенести гостевые реакции в аккаунт', 'GuestImportReport', 'GuestImport');
guestImport.description = 'Тело запроса ограничено 16 КиБ. Передайте только одно поле выбора: packedReactions или reactions. Повтор идентичного запроса с тем же requestKey возвращает сохранённый результат. После потери ответа повторите исходный запрос с исходным ключом.';
guestImport.responses['413'] = {description: 'Превышен предел 16 КиБ', content: json(ref('Error'))};
guestImport.responses['409'] = {description: 'IDEMPOTENCY_CONFLICT: ключ использован для другого набора', content: json(ref('Error'))};
guestImport.responses['410'] = {description: 'GUEST_STATE_EXPIRED: срок гостевого выбора истёк', content: json(ref('Error'))};
const operator = (...args) => {
    const operation = endpoint(...args);
    operation.tags = ['Каталог · OPERATOR'];
    operation.responses['403'] = {description: 'Требуется роль OPERATOR или действующий CSRF-токен', content: json(ref('Error'))};
    return operation;
};
const lockVersion = [{name: 'lockVersion', in: 'query', required: true, schema: revision}];
const adminDishes = '/admin/dishes';
const draftVersion = adminDishes + '/{id}/versions/{versionId}';
operator('post', adminDishes, 'Создать блюдо с черновиком', 'DraftCreated', object({code: catalogCode, recipe: ref('DraftRecipe')}), '201');
operator('get', adminDishes + '/{id}', 'Прочитать блюдо и историю версий', 'AdminDish');
operator('post', adminDishes + '/{id}/versions', 'Создать новую редакцию', 'DraftCreated', 'DraftRecipe', '201');
operator('put', draftVersion, 'Заменить содержимое черновика', 'DishVersion', 'DraftRecipe', '200', lockVersion)
    .responses['409'] = {description: 'Версия уже изменилась или опубликована', content: json(ref('Error'))};
operator('delete', draftVersion, 'Удалить черновик', null, null, '204', lockVersion);
operator('post', draftVersion + '/publish', 'Опубликовать версию', 'DishVersion', null, '200', lockVersion)
    .description = 'Для публикации требуются комплектный рецепт и ровно одна группа CATALOG_GROUP.';
operator('post', draftVersion + '/archive', 'Архивировать текущую опубликованную версию', null, null, '204');
const adminIngredients = '/admin/ingredients';
operator('post', adminIngredients, 'Создать ингредиент', 'AdminIngredient', object({code: catalogCode, fields: ref('IngredientFields')}), '201');
operator('get', adminIngredients + '/{id}', 'Прочитать ингредиент и историю цен', 'AdminIngredient');
operator('put', adminIngredients + '/{id}', 'Обновить ингредиент и аллергенную разметку', 'AdminIngredient', 'IngredientFields');
operator('post', adminIngredients + '/{id}/prices', 'Добавить цену с новой датой действия', null, 'IngredientPriceInput', '201');
operator('delete', adminIngredients + '/{id}', 'Удалить свободный ингредиент или деактивировать используемый', null, null, '204');
endpoint('post', '/auth/register', 'Создать аккаунт без автоматического входа', null, 'Credentials', '201', [], true).responses['201'].content = json(object({id: uuid}));
endpoint('post', '/auth/login', 'Войти и заменить идентификатор сессии', 'Account', 'Credentials', '200', [], true);
endpoint('post', '/auth/logout', 'Выйти', null, null, '204');
endpoint('get', '/me', 'Прочитать профиль', 'Profile');
endpoint('put', '/me/profile', 'Изменить имя/рост/вес', 'Profile', 'ProfileDetails');
endpoint('put', '/me/food-settings', 'Атомарно заменить пищевые настройки', 'SettingsResult', 'FoodSettings');
endpoint('delete', '/me', 'Удалить профиль и завершить все его сессии', null, object({
    email: {...str, format: 'email', maxLength: 254},
    currentPassword: {
        ...str,
        minLength: 12,
        maxLength: 128,
        format: 'password'
    }
}), '204');
endpoint('get', '/reference-data', 'Справочники и признак тестового каталога', null).responses['200'].content = json(object({
    allergens: arr(ref('Reference')),
    tags: arr(object({...schemas.Reference.properties, category: str})),
    mealTypes: arr(object({code: str, name: str})),
    demoMode: {type: 'boolean'},
    catalogSize: {type: 'integer', minimum: 0}
}));
endpoint('get', '/ingredients', 'Поиск ингредиентов', 'ReferencePage', null, '200', [...page, {
    name: 'q',
    in: 'query',
    schema: str
}]);
endpoint('get', '/dishes/feed', 'Допустимые непросмотренные блюда', 'AccountFeed', null, '200', page);
endpoint('get', '/dishes/{id}', 'Карточка и рецепт', 'Dish');
endpoint('put', '/dishes/{id}/reaction', 'Установить LIKE/SKIP', 'Decision', 'Reaction');
endpoint('delete', '/dishes/{id}/reaction', 'Отменить решение и избранное', null, null, '204');
endpoint('get', '/me/reactions', 'История последних решений', 'DishPage', null, '200', [...page, {
    name: 'reaction',
    in: 'query',
    schema: {...str, enum: ['LIKE', 'SKIP']}
}]);
endpoint('get', '/favorites', 'Избранные блюда', 'DishPage', null, '200', page);
endpoint('put', '/favorites/{id}', 'Избранное и LIKE', 'Decision');
endpoint('delete', '/favorites/{id}', 'Удалить избранное, сохранив LIKE', null, null, '204');
endpoint('get', '/meal-plans/eligibility', 'Готовность к генерации', 'Readiness');
const generate = endpoint('post', '/meal-plans/generate', 'Атомарная генерация меню', 'PlanView', 'Generate', '201', [{
    name: 'Idempotency-Key',
    in: 'header',
    required: true,
    schema: uuid
}]);
generate.responses['200'] = {description: 'Повтор того же ключа и запроса', content: json(ref('PlanView'))};
endpoint('get', '/meal-plans', 'Мои планы', 'PlanPage', null, '200', page);
endpoint('get', '/meal-plans/{id}', 'План с историческими расчётами и текущими конфликтами', 'PlanView');
endpoint('post', '/meal-plans/{id}/save', 'Проверить и сохранить меню', 'PlanView', 'Revision');
endpoint('get', '/meal-plans/{id}/items/{itemId}/alternatives', 'Разрешённые замены', 'DishPage', null, '200', page);
endpoint('patch', '/meal-plans/{id}/items/{itemId}', 'Изменить порцию или заменить блюдо', 'PlanView', 'Patch');
endpoint('get', '/meal-plans/{id}/shopping-list', 'Ингредиенты, суммы и даты цен', 'Shopping');
endpoint('get', '/meal-plans/{id}/items/{itemId}/recipe', 'Сохранённая версия рецепта с прежними ценами позиции', 'Dish');
endpoint('delete', '/meal-plans/{id}', 'Удалить свой план', null, null, '204', [{
    name: 'expectedRevision',
    in: 'query',
    required: true,
    schema: {type: 'integer', minimum: 1, format: 'int64'}
}]);
const doc = {
    openapi: '3.0.3',
    info: {
        title: 'По вкусу API',
        version: '0.1.0',
        description: 'Локальная рабочая версия. КБЖУ, цены и массы передаются десятичными строками. При 429 учитывайте Retry-After.'
    },
    servers: [{url: 'http://localhost:8080/api/v1'}],
    security: [{session: []}],
    paths,
    components: {securitySchemes: {session: {type: 'apiKey', in: 'cookie', name: 'SESSION'}}, schemas}
};
fs.mkdirSync('docs', {recursive: true});
fs.writeFileSync('docs/openapi.json', JSON.stringify(doc, null, 2) + '\n');
console.log('Exported OpenAPI:', Object.keys(paths).length, 'paths.');
