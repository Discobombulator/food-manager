# Локальная сверка приёмочных сценариев

Дата: 12.11.2026. Это результаты проверок на машине разработчика и изолированных PostgreSQL-базах. Финальная приёмка на целевом сервере не выполнена. Наличие автоматического сценария не означает исчерпывающую проверку всех вариантов поведения.

| Сценарий ТЗ | Локальные подтверждения |
|---|---|
| AT01 регистрация, дубль, пароль | HTTP accountSessionProfileAndCsrfLifecycle; Argon2id, уникальный логин |
| AT02 восстановление входа | Browser journey: перезагрузка, выход и повторный вход, сохранённый профиль и меню |
| AT03 прямой и возможный аллерген | EligibilityServiceTest; HTTP hard exclusions и possibleAllergenTraces; все составные блюда развёрнуты в плоские ингредиенты |
| AT04 реакции и избранное | HTTP favoritesReactionsCursorAndHardExclusions, повторы и отмена; browser journey |
| AT05 частичный просмотр | HTTP likeOnePerMeal выбирает только нужных кандидатов; UI readiness |
| AT06 1 и 7 дней | HTTP lifecycle, PlanGeneratorTest и browser journey: 4 и 28 позиций |
| AT07 нет завтрака/кандидатов | HTTP lifecycle: 422 с missingMealTypes до выбора блюд, без частичного плана |
| AT08 один кандидат | HTTP lifecycle: 28 позиций с REPEATED_DISHES; PlanGeneratorTest |
| AT09 контрольная арифметика | MealCalculationTest и scripts/verify-schema.sql: 250 г, 375 ккал, 75 ₽, 125 г ингредиента |
| AT10 замена | HTTP lifecycle, browser journey: новая позиция, пересчёт итогов и покупок; прежние цены при правке порции |
| AT11 новая версия и цена | HTTP newPublicationPreservesOldMenuRecipeAndTotals; SQL-протокол; исторический endpoint recipe |
| AT12 новая аллергия | HTTP lifecycle и browser journey: конфликт при чтении, сохранение заблокировано |
| AT13 ошибка в середине записи | HTTP snapshotWriteFailureRollsBackEntirePlan: внедрённая ошибка триггера, полный rollback |
| AT14 повтор после тайм-аута | HTTP concurrentDuplicateGenerationCreatesOnePlan; одинаковый ключ даёт тот же planId |
| AT15 две вкладки | HTTP concurrentEditsCannotOverwriteAndItemMustBelongToPlan: два параллельных PATCH, один 200, другой 409 |
| AT16 подмена идентификаторов | HTTP lifecycle и forged item: чужой план/item недоступен, 404 |
| AT17 CSRF и выход | HTTP accountSessionProfileAndCsrfLifecycle: 403 без токена, 401 после выхода |
| AT18 удаление аккаунта | HTTP deletingAccountInvalidatesAllBrowserSessions; внешний ключ V6 и SQL каскады |
| AT19 телефон и сбои сети | Playwright 375 px: навигация, кнопки и модальные окна; 503→повтор, 429→ожидание, оборванная реакция сохраняет карточку |
| AT20 восстановление | Локальные dump/restore V6 и 100 блюд; дополнительно Docker: 1000 пользователей, 10 318 меню, 294 492 снимка, новая БД и отдельное приложение. HTTP: вход, 28 позиций, 29 покупок, совпадение итогов. Команда 8,95 с, полный цикл проверки не более 185,393 с; recovery.md |

Проверки каталога дополнительно подтверждают 100 уникальных активных карточек, разбивку по страницам, источники, цены и генерацию недели на 1440 и 375 px. Они не подтверждают лабораторные КБЖУ, этикетки производителя, фактический выход при готовке или магазинные цены; см. catalog-sources.md.

Нагрузочные показатели и их пределы применимости — performance.md. Порядок восстановления — recovery.md. Удалённый CI подготовлен, но запуск в GitHub и приёмка 2 vCPU / 4 ГБ в этой сессии не проводились.
