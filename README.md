# По вкусу — Food Manager

Рабочая локальная версия планировщика: регистрация, профиль и ограничения, выбор блюд кнопками или свайпом, история, избранное, меню на 1–7 дней, замены и граммовки, сохранение и список покупок.

Включён **предварительный каталог из 100 блюд**: 25 завтраков, 25 перекусов и 50 сочетаний для обеда или ужина. Состав и выход опираются на открытые технологические карты, КБЖУ рассчитаны по USDA FoodData Central, изображения — открытые фото похожих блюд с явной подписью и атрибуцией. Цены ориентировочные; маркировка конкретных продуктов и следы аллергенов требуют проверки. Это рабочий справочный каталог, а не подтверждённый лечебный рацион. Подробнее: [источники и ограничения](docs/catalog-sources.md). Отдельные 12 демонстрационных рецептов сохранены для тестов.

Версия локального выпуска: **v0.1.0**. [Итог проверки](docs/release.md), [статусы задач](docs/tasks.md), [источники фотографий](docs/image-credits.md).

## Запуск

### Docker из чистого клона

Запустите Docker Desktop. Один раз создайте `.env` в корне проекта и замените значения `DB_PASSWORD` и `DB_ADMIN_PASSWORD` двумя разными паролями.

```powershell
Copy-Item .env.example .env
```

После настройки сборка и запуск выполняются одной командой из корня проекта:

```sh
docker compose up -d --build
```

Откройте http://localhost:8081/ после запуска контейнеров. PostgreSQL сохраняет данные в Docker-томе. Flyway применяет миграции при старте приложения. В PowerShell первый запуск можно также выполнить через `./src/tools/scripts/start-docker.ps1`: этот скрипт сам создаёт `.env` со случайными паролями.

### Запуск на Windows без Docker

Согласованный режим — локальная Windows и установленная PostgreSQL. Скрипты .ps1 проверены в PowerShell 7; запуск из IDE/Maven описан ниже. Из корня проекта: `.\src\tools\scripts\start-local.ps1` (первая сборка выполняется автоматически); после изменения кода — `.\src\tools\scripts\start-local.ps1 -Build`. Открыть http://localhost:8080/. Скрипт выбирает JDK 21, читает актуальный application.yml прямо из исходников и не подключает .env. Остановка — Ctrl+C. Для другого локального порта: -Port 8081.

Личный application.yml исключён из Git, его текущее содержимое сохранено. После чистого клонирования скрипт создаёт его из application.example.yml и просит заполнить локальный пароль перед первым запуском. Для запуска из IDE сначала скопируйте пример вручную. Docker использует пример и отдельный .env; личный файл не передаётся даже в контекст сборки образа.

Нужны JDK 21, Maven 3.6.3+, Node.js 18+ и PostgreSQL 17. Подключение для ручного запуска находится прямо в `src/main/resources/application.yml`: база `foodManagerDB`, пользователь `postgres`, пароль — ваше локальное значение в файле. `.env` сейчас не читается. Отдельный Docker-запуск описан ниже.

Перед первым запуском или после изменения интерфейса:

```powershell
cd src/main/resources/frontend
npm ci
npm run build
cd ../../../..
```

Запустить `ru.foodmanager.FoodManagerApplication` из IDE с JDK 21 либо `mvn spring-boot:run` из корня. Открыть **http://localhost:8080/**. Flyway применит миграции, демо-каталог загрузится автоматически. Создать аккаунт, войти, указать имя и подтвердить анкету. Лайкнуть хотя бы одно блюдо для каждого приёма пищи — после этого доступно меню.

При ошибке 28P01 проверить пароль роли и адрес БД в application.yml. Параметры запуска и переменные SPRING_DATASOURCE_* имеют приоритет над файлом. Не редактировать уже применённые миграции: добавлять следующую.

## Интерфейс и сборка

Для разработки оставить сервер на 8080 и выполнить `npm run dev` в src/main/resources/frontend. Открыть адрес Vite (обычно http://127.0.0.1:5173). Запросы /api и /images проксируются к серверу. `npm run build` проверяет TypeScript и помещает сборку в ресурсы Spring Boot. Сгенерированные JS/CSS/index.html игнорируются Git; исходники и lockfile сохраняются.

После сборки интерфейса выполнить `mvn verify`. Итог: `target/food-manager-1.0-SNAPSHOT.jar`. Запуск: `java -jar target/food-manager-1.0-SNAPSHOT.jar`. На Windows остановить этот процесс перед повторной сборкой JAR, иначе файл блокируется.

## Проверки

```powershell
mvn test # Без TEST_DB_URL интеграционные HTTP-тесты явно пропускаются.
$env:TEST_DB_URL = 'jdbc:postgresql://localhost:5432/food_manager_test'
$env:TEST_DB_USER = 'food_test'
$env:TEST_DB_PASSWORD = 'пароль-тестовой-базы'
mvn verify
psql -h localhost -U food_test -d food_manager_test -v ON_ERROR_STOP=1 -f src/tools/scripts/verify-schema.sql
```

Использовать отдельную тестовую БД с именем, оканчивающимся на _test. Профиль test отклоняет другое имя до создания пула и запуска миграций. HTTP-тесты записывают тестовые аккаунты, рецепты и рационы; SQL-протокол откатывает свою фикстуру. Если общий кэш Maven недоступен, добавить `-Dmaven.repo.local=.cache/m2`.

Браузерные тесты ожидают отдельный тестовый сервер на 18080. В src/main/resources/frontend выполнить `npx playwright test`. На Windows используется Edge, в CI Chromium. Проверяются desktop и 375 px, замены, порции, покупки, перезагрузка, повторный вход и отсутствие ошибок JS. Отчёты: src/main/resources/frontend/playwright-report и src/main/resources/frontend/test-results. CI собирает обе части и запускает серверные, SQL и браузерные проверки. Удалённый CI в этой сессии не запускался.

## Данные и эксплуатация

Формат и команды импорта — в docs/catalog.md. Публичного API редактирования нет. Для рабочего каталога выключить catalog.demo-enabled и загрузить проверенные данные. Цены справочные.

Календарь Asia/Yekaterinburg, Argon2id, JDBC-сессии 60 минут, CSRF. Настраиваемые лимиты: limits.login-per-account, limits.login-per-ip, limits.registration-per-ip, limits.generation-per-user. Ограничитель рассчитан на один экземпляр сервера. JSON-тело API ограничено 64 KiB; ответы имеют X-Trace-Id.

Локальные cookies подходят для HTTP. Перед публичным выпуском нужны HTTPS/Secure cookie, внешние секреты. Health: /actuator/health/liveness доступен без входа, остальные служебные маршруты требуют роли OPERATOR.

## Документация

- [Исходное ТЗ](docs/specification.txt)
- [Архитектура и БД](docs/architecture.md)
- [HTTP API](docs/api.md)
- [Импорт каталога](docs/catalog.md)
- [Статусы D01–D49](docs/tasks.md)
- [Отчёт](docs/progress-report.md)
- [Проверки AT01–AT20](docs/acceptance.md)
- [Источники 100 блюд](docs/catalog-sources.md)
- [Основания справочных цен](docs/catalog-prices.md)
- [Порядок обновления](docs/updating.md)

## Воспроизводимый запуск проверок

Добавлен Maven Wrapper 3.3.4 с Maven 3.9.9: Windows .\mvnw.cmd, Linux sh ./mvnw. Системный Maven теперь необязателен. Полная локальная команда PowerShell: .\src\tools\scripts\verify.ps1; при обязательных HTTP-тестах .\src\tools\scripts\verify.ps1 -RequireIntegration (с TEST_DB_URL/USER/PASSWORD отдельной тестовой БД). Команда собирает интерфейс, затем сервер, и не скрывает пропуск HTTP-тестов.

Ручные настройки остаются в application.yml. Профиль test использует только TEST_DB_*; интеграционные тесты включают его явно. Профиль production подготовлен для последнего этапа: требуются PRODUCTION_DB_URL, PRODUCTION_DB_USER, PRODUCTION_DB_PASSWORD, демо-автозагрузка отключена, Secure cookie включена. Активация: SPRING_PROFILES_ACTIVE=production. Сам .env по-прежнему не читается.

Контракт для импорта в Postman: docs/openapi.json.

Отдельная браузерная проверка каталога 100 блюд запускается против изолированного сервера с настройками каталога по умолчанию: задать REFERENCE_CATALOG=1 и UI_BASE_URL=http://localhost:18083, затем в src/main/resources/frontend выполнить npx playwright test reference.spec.cjs --output=test-results-reference. HTML-отчёт сохраняется в src/main/resources/frontend/playwright-report-reference. Основные journey/errors используют отдельный сервер с catalog.builtin-path=classpath:catalog/demo.json. Не запускать эти тесты на личной базе: они создают аккаунты и меню.

## Структура проекта

- `src/main/java` — сервер Spring Boot.
- `src/main/resources/frontend` — весь frontend: React/TypeScript, стили, npm/Vite и браузерные проверки.
- `src/main/resources/static` — готовая веб-сборка и изображения; исходники frontend и node_modules в JAR не включаются.
- `src/main/resources/db` — миграции БД.
- Dockerfile, compose.yml, nginx.conf и .env.example находятся в корне.
- `src/tools/scripts` содержит команды запуска, проверки и импорта. В `src/tools/content` хранятся источники каталога, в `src/tools/docker` — скрипт настройки роли PostgreSQL.
- `.cache` и `target` — игнорируемые локальные данные и результаты сборки.
