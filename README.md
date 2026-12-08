# По вкусу — Food Manager

Рабочая локальная версия планировщика: регистрация, профиль и ограничения, выбор блюд кнопками или свайпом, история,
избранное, меню на 1–7 дней, замены и граммовки, сохранение и список покупок.

На пустой базе загружается **стартовый каталог из 150 блюд**: 38 завтраков, 37 обедов, 38 перекусов и 37 ужинов. Состав и
выход опираются на открытые технологические карты, КБЖУ рассчитаны по USDA FoodData Central, изображения — открытые фото
похожих блюд с явной подписью и атрибуцией. Цены ориентировочные; маркировка конкретных продуктов и следы аллергенов
требуют проверки. Это рабочий справочный каталог, а не подтверждённый лечебный рацион.
Подробнее: [источники и ограничения](docs/catalog-sources.md). Отдельные 12 демонстрационных рецептов сохранены для
тестов.

*Цель первого выпуска каталога 1.2 — 150 блюд: по 38 завтраков и перекусов, по 37 обедов и ужинов.
Текущие счётчики и распределение по группам доступны оператору на странице `/admin/dishes/coverage`.*

Сведения об источниках и текущем наполнении приведены в [отчёте каталога](docs/catalog-sources.md).

## Запуск

### Docker из чистого клона

Запустите Docker Desktop с Docker Compose 2.23.1 или новее. Один раз создайте `.env` в корне проекта и замените значения `DB_PASSWORD` и
`DB_ADMIN_PASSWORD` двумя разными паролями.

```powershell
Copy-Item .env.example .env
```

Загрузите оба подмодуля и добавьте в корневой `.env` параметры `AUTENTIGO_*` и `RAJTIGO_*` из `.env.example`.
Задайте пароли обеих баз Autentigo и Rajtigo, настройки SMTP и ключи JWT (EC P-256, закрытый ключ PKCS#8,
открытый ключ SPKI). Пример генерации ключей есть в `autentigo/justfile`. Вставьте содержимое PEM в `.env`,
записав переводы строк как `\n`. Сборка и запуск из корня проекта:

```sh
git submodule update --init autentigo rajtigo
docker compose up -d --build
```

Compose запускает один сервер PostgreSQL с отдельными базами `food_manager`, `autentigo` и `rajtigo` и отдельной
ограниченной ролью для каждого сервиса. Контейнер `db-init` идемпотентно создаёт базы и роли при каждом запуске.
Откройте http://localhost:8081/ после запуска контейнеров. PostgreSQL сохраняет данные в Docker-томе. Liquibase применяет
миграции при старте приложений. После настройки Autentigo запуск в PowerShell также доступен через
`./src/tools/scripts/start-docker.ps1`.

При обновлении старого локального Compose-стека сначала сохраните базы Autentigo и Rajtigo, пока старые контейнеры
ещё доступны:

```sh
docker compose exec -T autentigo-db pg_dump -U autentigo -Fc autentigo > autentigo.dump
docker compose exec -T rajtigo-db pg_dump -U rajtigo -Fc rajtigo > rajtigo.dump
```

После обновления `compose.yml` запустите только общий сервер и provision-контейнер, затем импортируйте данные до запуска
приложений:

```sh
docker compose up -d db
docker compose run --rm db-init
docker compose exec -T db pg_restore -U postgres --role=autentigo --no-owner --no-acl -d autentigo - < autentigo.dump
docker compose exec -T db pg_restore -U postgres --role=rajtigo --no-owner --no-acl -d rajtigo - < rajtigo.dump
docker compose up -d --build --remove-orphans
```

Старые тома сохраняются при обновлении; их можно удалить вручную после проверки перенесённых данных.

Регистрация и вход используют адрес электронной почты. Autentigo хранит учётные данные в собственной базе PostgreSQL.
Food Manager хранит UUID из Autentigo и данные профиля; access token передаётся браузером в cookie, недоступной
JavaScript, и не сохраняется в базе Food Manager. Браузер отправляет токен с запросами, а Food Manager и Rajtigo
проверяют его подпись и срок действия. Rajtigo проверяет разрешение `food_manager.manage_catalog` для маршрутов
оператора; без выданного разрешения доступ закрыт.

Чтобы создать новую учётную запись администратора каталога, из корня проекта выполните:

```sh
just register-admin admin@example.com
```

Команда запросит новый пароль и его подтверждение, создаст аккаунт через Food Manager/Autentigo, заявит namespace,
создаст разрешение `food_manager.manage_catalog` и роль `food_manager.catalog_admin`, затем выдаст роль аккаунту.
Если email уже существует (например, после неудачного предыдущего запуска), команда попросит подтвердить продолжение
на этой учётной записи.
Rajtigo Swagger UI доступен на http://localhost:8090/v1/docs для последующего управления ролями и выдачами. Порт
Rajtigo привязан только к loopback; измените `RAJTIGO_PORT`, если 8090 занят.
Удаление профиля удаляет данные Food Manager и очищает cookie в браузере; аккаунтом Autentigo по-прежнему управляет
Autentigo. Существующие профили сохраняются по UUID. Для входа в старую учётную запись Autentigo используйте её
служебный адрес вида `<UUID>@foodmanager.invalid` и прежний пароль. Такие адреса не получают письма для сброса пароля.
Порты Autentigo и Rajtigo доступны только контейнерам сети `auth`.

### Podman на Linux

Используйте те же `.env` и подмодуль Autentigo, что и при запуске с Docker. Нужны rootless Podman и провайдер
`docker-compose` (он входит в `nix develop` на Linux). Из корня проекта:

```sh
systemctl --user start podman.socket
nix develop --command sh src/tools/scripts/start-podman.sh
```

Скрипт собирает образы через Podman и запускает тот же `compose.yml` через сокет Podman. Для просмотра состояния и логов
войдите в `nix develop` и выполните:

```sh
export DOCKER_HOST="unix://${XDG_RUNTIME_DIR}/podman/podman.sock"
docker-compose ps
docker-compose logs -f
```

Docker и Podman используют отдельные тома PostgreSQL. Для запуска обоих стеков одновременно задайте другой `APP_PORT`
для Podman. Команда `docker-compose down` останавливает стек и сохраняет тома.

### Запуск на Windows без Docker

Согласованный режим — локальная Windows и установленная PostgreSQL. Скрипты .ps1 проверены в PowerShell 7; запуск из
IDE/Maven описан ниже. Из корня проекта: `.\src\tools\scripts\start-local.ps1` (первая сборка выполняется
автоматически); после изменения кода — `.\src\tools\scripts\start-local.ps1 -Build`. Открыть http://localhost:8080/.
Скрипт выбирает JDK 21, читает актуальный application.yml прямо из исходников и не подключает .env. Остановка — Ctrl+C.
Для другого локального порта: -Port 8081.
Для регистрации и входа при запуске без Docker задайте `AUTH_AUTENTIGO_URL` с адресом запущенного Autentigo.

Личный application.yml исключён из Git, его текущее содержимое сохранено. После чистого клонирования скрипт создаёт его
из application.example.yml и просит заполнить локальный пароль перед первым запуском. Для запуска из IDE сначала
скопируйте пример вручную. Docker использует пример и отдельный .env; личный файл не передаётся даже в контекст сборки
образа.

Нужны JDK 21 и PostgreSQL 17. Подключение для ручного запуска находится прямо в
`src/main/resources/application.yml`: база `foodManagerDB`, пользователь `postgres`, пароль — ваше локальное значение в
файле. `.env` сейчас не читается. Отдельный Docker-запуск описан ниже.

Запустить `ru.foodmanager.FoodManagerApplication` из IDE с JDK 21 либо `mvn spring-boot:run` из корня. Открыть
http://localhost:8080/. Liquibase применит миграции, демо-каталог загрузится автоматически. Создать аккаунт, войти,
указать имя и подтвердить анкету. Лайкнуть хотя бы одно блюдо для каждого приёма пищи — после этого доступно меню.

При ошибке 28P01 проверить пароль роли и адрес БД в application.yml. Параметры запуска и переменные SPRING_DATASOURCE_*
имеют приоритет над файлом.

При обновлении Liquibase считывает историю Flyway, отмечает уже применённые версии V1–V13 и выполняет оставшиеся.
Исходные SQL-файлы и таблица истории Flyway сохраняются. Следующие изменения схемы добавляйте в журнал Liquibase
в `src/main/resources/db/changelog`.

## Интерфейс и сборка

Spring MVC отображает страницы из `src/main/resources/templates`. Браузерные скрипты и стили находятся в
`src/main/resources/static/page-assets`. Для сборки приложения выполните `.\mvnw.cmd clean package -DskipTests`.
Готовый JAR находится в `target/food-manager-1.0-SNAPSHOT.jar`.

## Проверки

```powershell
mvn test # Без TEST_DB_URL интеграционные HTTP-тесты явно пропускаются.
$env:TEST_DB_URL = 'jdbc:postgresql://localhost:5432/food_manager_test'
$env:TEST_DB_USER = 'food_test'
$env:TEST_DB_PASSWORD = 'пароль-тестовой-базы'
mvn verify
psql -h localhost -U food_test -d food_manager_test -v ON_ERROR_STOP=1 -f src/tools/scripts/verify-schema.sql
```

Использовать отдельную тестовую БД с именем, оканчивающимся на _test. Профиль test отклоняет другое имя до создания пула
и запуска миграций. HTTP-тесты записывают тестовые аккаунты, рецепты и рационы; SQL-протокол откатывает свою фикстуру.
Если общий кэш Maven недоступен, добавить `-Dmaven.repo.local=.cache/m2`.

Браузерные тесты ожидают отдельный тестовый сервер на 18080. В src/main/resources/frontend выполнить
`npx playwright test`. На Windows используется Edge. Проверяются desktop и 375 px, замены, порции, покупки,
перезагрузка, повторный вход и отсутствие ошибок JS. Отчёты: src/main/resources/frontend/playwright-report и
src/main/resources/frontend/test-results.

## Данные и эксплуатация

Формат и порядок загрузки описаны в разделе [«Импорт дополнительных блюд»](#импорт-дополнительных-блюд). Публичного API редактирования нет. Для рабочего каталога выключить
catalog.demo-enabled и загрузить проверенные данные. Цены справочные.

Календарь Asia/Yekaterinburg, Argon2id, JDBC-сессии 60 минут, CSRF. Настраиваемые лимиты: limits.login-per-account,
limits.login-per-ip, limits.registration-per-ip, limits.generation-per-user. Ограничитель рассчитан на один экземпляр
сервера. Для ленты и переноса гостевого выбора предел JSON-тела составляет 16 КиБ, для остальных JSON API — 64 КиБ. Ответы содержат X-Trace-Id.

Локальные cookies подходят для HTTP. Перед публичным выпуском нужны HTTPS/Secure cookie, внешние секреты. Health:
/actuator/health/liveness доступен без входа, остальные служебные маршруты требуют роли OPERATOR.

Оператор может открыть `/actuator/metrics/http.server.requests` для агрегированных HTTP-показателей.
Параметр `tag=status:401` отбирает ответы без входа, `tag=status:409` — конфликты.
Список доступных значений status возвращается в availableTags. Для конкретного 5xx используйте его
значение, например `/actuator/metrics/http.server.requests?tag=status:500`.
Счётчики относятся к текущему процессу приложения и сбрасываются при его перезапуске.
При обращении по ошибке используйте X-Trace-Id ответа. Необработанные ошибки журналируются с этим
идентификатором и типом исключения.

## Документация

- [HTTP API (OpenAPI)](docs/openapi.json)
- [Гостевой режим и хранение выбора](docs/guest-mode.md)
- [Чередование категорий и курсоры ленты](docs/discovery-feed.md)
- [Результаты проверок версии 1.2](docs/acceptance-v1.2.md)
- [Выполнение задач C01–C28](docs/plan-v1.2.md)
- [Импорт каталога](#импорт-дополнительных-блюд)
- [Источники, цены и наполнение стартового каталога](docs/catalog-sources.md)
- [Отключение и повторное включение функций](#отключение-гостевого-подбора-и-смешивания-ленты)

### Публичный запуск для защиты

На Linux-сервере с Docker Compose направьте DNS-запись `PUBLIC_DOMAIN` на сервер и откройте TCP-порты 80 и 443.
Получите Autentigo по HTTPS из рабочей копии проекта.

```sh
git -c url.https://github.com/.insteadOf=git@github.com: submodule update --init --recursive
```

Создайте серверный `.env` по `.env.example`. Укажите домен, отдельные пароли обеих баз данных и пару JWT-ключей Autentigo.
Для новой пары ключей используйте `openssl genpkey -algorithm EC -pkeyopt ec_paramgen_curve:prime256v1 -out jwt-private.pem`
и `openssl pkey -in jwt-private.pem -pubout -out jwt-public.pem`. Добавьте содержимое PEM-файлов в
`AUTENTIGO_JWT_PRIVATE_KEY_PEM` и `AUTENTIGO_JWT_PUBLIC_KEY_PEM` как многострочные значения в одинарных кавычках.
Для нового стенда оставьте `CATALOG_DEMO_ENABLED=true`, чтобы при первом запуске загрузился справочный каталог.

```sh
docker compose -f compose.yml -f compose.production.yml config --quiet
docker compose -f compose.yml -f compose.production.yml up -d --build --wait
```

Caddy обслуживает HTTPS по указанному домену. Тома PostgreSQL и сертификаты сохраняются при пересборке контейнеров.
После запуска проверьте `/actuator/health/liveness` по HTTPS, затем регистрацией нового пользователя проверьте вход,
создание рациона, запись в дневнике и скачивание списка покупок.

### Импорт дополнительных блюд

Войдите под ролью OPERATOR и откройте `/admin/catalog/import`. Выберите
[`catalog-expansion-import.json`](src/tools/content/catalog-expansion-import.json), отметьте «Разрешить предварительный
каталог» и нажмите «Проверить файл». После успешной проверки нажмите «Опубликовать проверенный файл».
Пакет обновляет карточки по их кодам и добавляет недостающие. Остальные блюда остаются активными.
В формате импорта версии 2 для каждой карточки укажите `primaryFeedType` и один тег из категории `CATALOG_GROUP`.
[`reference-current.json`](src/main/resources/catalog/reference-current.json) содержит полный стартовый набор из 150 блюд
с группами. Его публикация создаёт новую справочную редакцию карточек с теми же кодами, если содержимое отличается
от текущей публикации. Исторические редакции сохраняются. При обычном запуске уже существующий каталог сохраняется.

### Отключение гостевого подбора и смешивания ленты

В файле `.env` рядом с `compose.yml` можно отключить функции независимо:

```dotenv
DISCOVERY_GUEST_DISCOVERY_ENABLED=false
DISCOVERY_MIXED_FEED_ENABLED=false
```

Примените настройки командой `docker compose up -d --no-deps app`. Compose пересоздаст контейнер приложения при изменении настроек. PostgreSQL продолжит работать с тем же томом.

При выключенном гостевом подборе главная страница направляет гостя на вход. После входа доступны подбор и сохранённые меню. При выключенном смешивании лента использует последовательную выдачу. Если вкладка была открыта до изменения, обновите страницу, чтобы начать выдачу с новым курсором.

Для повторного включения задайте нужному параметру `true` и выполните ту же команду. В ручном локальном запуске действуют те же переменные окружения. Каталог, реакции аккаунтов и сохранённые меню хранятся в PostgreSQL.

### Нагрузочная проверка

На изолированном стенде с текущими 150 блюдами запустите `node src/tools/scripts/measure-discovery.cjs http://127.0.0.1:8080 20 10`. Скрипт отправляет 200 запросов к ленте, передаёт 512 упакованных решений и проверяет p95, статусы и Cache-Control. Для замера с одного IP временно задайте повышенные `LIMITS_GUEST_FEED_BURST` и `LIMITS_GUEST_FEED_PER_MINUTE` только на измерительном экземпляре. Для подсчёта SQL на отдельной базе используйте `pg_stat_statements` и сбросьте статистику после прогрева.

### Репетиция восстановления PostgreSQL

Используйте две разные локальные базы с суффиксом `_test`. В исходной тестовой базе нужен сохранённый рацион со снимками состава и цен.

```powershell
pg_dump -h 127.0.0.1 -U food_test -Fc -f acceptance.dump food_manager_test
createdb -h 127.0.0.1 -U food_test food_manager_restored_test
pg_restore -h 127.0.0.1 -U food_test --exit-on-error -d food_manager_restored_test acceptance.dump
.\src\tools\scripts\verify-restored-db.ps1 -SourceDatabase food_manager_test -RestoredDatabase food_manager_restored_test
```

Проверка сравнивает схему и контрольные суммы строк каталога, цен, истории миграций и сохранённых рационов. После сравнения запустите приложение на восстановленной базе с обоими флагами подбора выключенными. Проверьте вход, открытие сохранённого рациона и список покупок, затем повторите проверку с включёнными флагами.

## Воспроизводимый запуск проверок

Добавлен Maven Wrapper 3.3.4 с Maven 3.9.9: Windows .\mvnw.cmd, Linux sh ./mvnw. Системный Maven теперь необязателен.
Полная локальная команда PowerShell: .\src\tools\scripts\verify.ps1; при обязательных HTTP-тестах
.\src\tools\scripts\verify.ps1 -RequireIntegration (с TEST_DB_URL/USER/PASSWORD отдельной тестовой БД). Команда собирает
приложение и сообщает о пропуске HTTP-тестов, когда отдельная БД не задана.

Ручные настройки остаются в application.yml. Профиль test использует только TEST_DB_*; интеграционные тесты включают его
явно. Профиль production подготовлен для последнего этапа: требуются PRODUCTION_DB_URL, PRODUCTION_DB_USER,
PRODUCTION_DB_PASSWORD, демо-автозагрузка отключена, Secure cookie включена. Активация:
SPRING_PROFILES_ACTIVE=production. Сам .env по-прежнему не читается.

Контракт для импорта в Postman: docs/openapi.json.

Отдельная браузерная проверка справочного каталога запускается против изолированного сервера с настройками каталога по
умолчанию: задать REFERENCE_CATALOG=1 и UI_BASE_URL=http://localhost:18083, затем в src/main/resources/frontend
выполнить npx playwright test reference.spec.cjs --output=test-results-reference. HTML-отчёт сохраняется в
src/main/resources/frontend/playwright-report-reference. Основные journey/errors используют отдельный сервер с
catalog.builtin-path=classpath:catalog/demo.json. Не запускать эти тесты на личной базе: они создают аккаунты и меню.

## Структура проекта

- `src/main/java` — сервер Spring Boot.
- `src/main/resources/frontend` — браузерные проверки Playwright.
- `src/main/resources/templates` и `src/main/resources/static` — страницы Thymeleaf, JavaScript, CSS и изображения.
- `src/main/resources/db` — миграции БД.
- Dockerfile, compose.yml, nginx.conf и .env.example находятся в корне.
- `src/tools/scripts` содержит команды запуска, проверки и импорта. В `src/tools/content` хранятся источники каталога.
  Роли и базы PostgreSQL создаются скриптом `src/tools/containers/postgres-provision.sh`.
- `.cache` и `target` — игнорируемые локальные данные и результаты сборки.
