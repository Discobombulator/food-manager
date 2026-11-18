// Declarative API contract. Run `node src/tools/scripts/export-openapi.cjs` after a contract change.
const fs = require('node:fs');
const str = {type: 'string'}, uuid = {...str, format: 'uuid'}, decimal = {...str, pattern: '^-?[0-9]+(\\.[0-9]+)?$'};
const arr = items => ({type: 'array', items});
const ref = name => ({$ref: '#/components/schemas/' + name});
const object = (properties, required = Object.keys(properties)) => ({type: 'object', required, properties});
const nullable = schema => ({...schema, nullable: true});
const schemas = {
    Error: object({
        code: str,
        message: str,
        fieldErrors: {type: 'object', additionalProperties: str},
        details: {type: 'object'},
        traceId: uuid
    }),
    Nutrition: object({kcal: decimal, protein: decimal, fat: decimal, carbs: decimal}),
    Csrf: object({csrfToken: str, headerName: str}),
    Credentials: object({
        login: {...str, pattern: '^[a-zA-Z0-9_]{3,32}$'},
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
    nutritionBasis: str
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

endpoint('get', '/auth/csrf', 'Получить CSRF-токен', 'Csrf', null, '200', [], true);
endpoint('post', '/auth/register', 'Создать аккаунт без автоматического входа', null, 'Credentials', '201', [], true).responses['201'].content = json(object({id: uuid}));
endpoint('post', '/auth/login', 'Войти и заменить идентификатор сессии', 'Account', 'Credentials', '200', [], true);
endpoint('post', '/auth/logout', 'Выйти', null, null, '204');
endpoint('get', '/me', 'Прочитать профиль', 'Profile');
endpoint('put', '/me/profile', 'Изменить имя/рост/вес', 'Profile', 'ProfileDetails');
endpoint('put', '/me/food-settings', 'Атомарно заменить пищевые настройки', 'SettingsResult', 'FoodSettings');
endpoint('delete', '/me', 'Удалить аккаунт и все его сессии', null, object({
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
endpoint('get', '/dishes/feed', 'Допустимые непросмотренные блюда', 'DishPage', null, '200', page);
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
        description: 'Локальная рабочая версия. КБЖУ/цены/массы — decimal-строки. Ошибки: 400/401/403/404/409/413/422/429/500. При 429 учитывать Retry-After. Каталог редактируется только операторским импортом.'
    },
    servers: [{url: 'http://localhost:8080/api/v1'}],
    security: [{session: []}],
    paths,
    components: {securitySchemes: {session: {type: 'apiKey', in: 'cookie', name: 'SESSION'}}, schemas}
};
fs.mkdirSync('docs', {recursive: true});
fs.writeFileSync('docs/openapi.json', JSON.stringify(doc, null, 2) + '\n');
console.log('Exported OpenAPI:', Object.keys(paths).length, 'paths.');
