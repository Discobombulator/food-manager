# HTTP API

Префикс /api/v1, JSON UTF-8, camelCase. UUID и decimal строками, даты YYYY-MM-DD, моменты ISO 8601. Пользователь берётся из сессии, доверенного параметра userId нет. Неизвестные JSON-поля отклоняются. Клиент отображает серверные суммы.

## Авторизация

GET /auth/csrf выдаёт csrfToken и headerName и создаёт сессию. Передавать cookie SESSION и токен в указанном заголовке во всех изменяющих запросах, включая регистрацию и вход. После входа меняется session id и сбрасывается CSRF; получить токен повторно. После выхода тоже запросить новый токен. Сессия JDBC, 60 минут, HttpOnly/SameSite=Lax, локально Secure=false.

## Реализованные маршруты

| Метод | Путь | Вход / результат |
|---|---|---|
| GET | /auth/csrf | Гость; 200 csrfToken, headerName |
| POST | /auth/register | login 3–32 [a-zA-Z0-9_], password 12–128; 201 id, Location /api/v1/me, без автоматического входа |
| POST | /auth/login | login, password; 200 id/name/onboardingCompleted |
| POST | /auth/logout | 204 |
| GET | /me | Профиль и наборы ограничений, restrictionsRevision |
| PUT | /me/profile | name 1–80, heightCm? 50–260 (1 знак), weightKg? 10–500 (2 знака); профиль |
| PUT | /me/food-settings | allergenIds[], excludedIngredientIds[], preferenceTagIds[], onboardingCompleted; поля профиля + affectedSavedPlans |
| DELETE | /me | currentPassword; 204, удаление личных данных и всех сессий |
| GET | /reference-data | allergens, tags, mealTypes, demoMode, catalogSize |
| GET | /ingredients | q?, cursor?, limit?; активные ингредиенты |
| GET | /dishes/feed | cursor?, limit?; допустимые карточки без реакций, предпочтения по убыванию, затем dishId |
| GET | /dishes/{id} | Текущая/последняя архивная версия, состав, шаги, nutrition100g, cost100g, eligibility |
| PUT | /dishes/{id}/reaction | reaction LIKE/SKIP; SKIP снимает избранное |
| DELETE | /dishes/{id}/reaction | 204, снимает решение и избранное |
| GET | /me/reactions | reaction? LIKE/SKIP, cursor?, limit?; последние решения первыми |
| PUT | /favorites/{id} | LIKE и избранное одной транзакцией; итоговое состояние |
| DELETE | /favorites/{id} | 204, сохраняет LIKE |
| GET | /favorites | cursor?, limit?; последние добавленные первыми |
| GET | /meal-plans/eligibility | candidateCounts, missingMealTypes, canGenerate |
| POST | /meal-plans/generate | startDate, daysCount 1–7, UUID в Idempotency-Key; 201 новый план, 200 повтор |
| GET | /meal-plans | cursor?, limit?; свои планы |
| GET | /meal-plans/{id} | View: plan, items, dayTotals, totals, warnings, hasConflicts |
| GET | /meal-plans/{id}/items/{itemId}/alternatives | cursor?, limit?; разрешённые LIKE нужного приёма пищи |
| PATCH | /meal-plans/{id}/items/{itemId} | expectedRevision и ровно одно из portionGrams / dishId; View |
| POST | /meal-plans/{id}/save | expectedRevision; View, повтор SAVED той же ревизии идемпотентен |
| GET | /meal-plans/{id}/shopping-list | items с grams/cost/priceDates, totalCost, warnings, hasConflicts |
| DELETE | /meal-plans/{id} | expectedRevision в query; 204 |

Списки: items, nextCursor (null в конце), limit 1–50 (по умолчанию 20). Выдача включает restrictionsRevision; старый cursor после изменения настроек даёт FEED_CHANGED. История и избранное показывают теперь запрещённые блюда с причинами. Повторы генератора помечаются repeated и REPEATED_DISHES.

## Правила меню

Дата генерации от сегодня до 365 дней вперёд в Asia/Yekaterinburg. Требуется завершённая анкета и разрешённый LIKE для всех четырёх приёмов пищи. При нехватке 422 с missingMealTypes/candidateCounts без частичной записи. Один Idempotency-Key и одинаковые дата/дни дают тот же planId; другой запрос с этим ключом — IDEMPOTENCY_CONFLICT.

Блокировки users → meal_plans, expectedRevision сравнивается под блокировкой. Правка увеличивает revision. Смена порции использует исходный рецепт и прежние цены позиции; замена — текущую публикацию и новые цены. Снятие лайка не меняет сохранённые позиции. Текущие пищевые запреты проверяются при чтении и изменении; конфликтующее меню сохранить нельзя.

## Ошибки и повторы

Ошибка: code, message, fieldErrors, details, traceId. Заголовок X-Trace-Id совпадает с traceId. SQL/stack trace/секреты не возвращаются. JSON API ограничен 64 KiB.

| HTTP | Коды |
|---|---|
| 400 | VALIDATION_ERROR |
| 401 | AUTH_REQUIRED, INVALID_CREDENTIALS |
| 403 | CSRF_INVALID, ACCESS_DENIED |
| 404 | NOT_FOUND, также для чужого плана/чужого itemId |
| 409 | LOGIN_TAKEN, VERSION_CONFLICT, IDEMPOTENCY_CONFLICT, FEED_CHANGED |
| 413 | REQUEST_TOO_LARGE |
| 422 | ONBOARDING_REQUIRED, INSUFFICIENT_CANDIDATES, RESTRICTION_CONFLICT |
| 429 | RATE_LIMITED; Retry-After и details.retryAfterSeconds |
| 500 | INTERNAL_ERROR; traceId для обращения |

Лимиты одного экземпляра: 5 неудачных входов/15 минут/логин, 30/IP; 10 регистраций/час/IP; 10 генераций/минуту/пользователь. Параллельные попытки входа резервируют ёмкость окна, чтобы не обходить лимит. Настройки limits.*.

После тайм-аута генерации повторять тот же ключ (клиент хранит его в sessionStorage). После ошибки PATCH сначала прочитать актуальный план. PUT реакций и избранного идемпотентны. Не повторять изменения автоматически после CSRF-ошибки. При 429 ждать Retry-After.

Дополнительный GET /meal-plans/{id}/items/{itemId}/recipe открывает именно сохранённую версию рецепта с ценами позиции. Принадлежность item плану и владельцу проверяется. Машиночитаемый контракт для Postman: docs/openapi.json (OpenAPI 3.0.3); обновление: node scripts/export-openapi.cjs.

Служебные маршруты: GET /actuator/health/liveness открыт; /actuator/health, /actuator/health/readiness и /actuator/metrics требуют роли OPERATOR. Обычная регистрация выдаёт только USER.

Ответ PUT /me/food-settings сохраняет плоские поля профиля и добавляет affectedSavedPlans. Это число собственных меню в состоянии SAVED, содержащих ингредиенты, которых касаются добавленные или снятые аллергены/исключения. Одно меню считается один раз независимо от числа позиций. MAY_CONTAIN учитывается так же, как CONTAINS. Черновики и чужие меню не учитываются. Повтор тех же настроек и изменение только мягких предпочтений возвращают 0. Число не означает автоматическую замену блюд или число только новых конфликтов: снятие запрета тоже затрагивает меню. Актуальные конфликты возвращаются при чтении меню.

Целочисленные поля JSON (включая daysCount, expectedRevision и schemaVersion импорта) отклоняют дробные числа. Денежные значения и КБЖУ возвращаются десятичными строками без экспоненциальной записи.
