package ru.foodmanager;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.HttpStatus;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.service.AutentigoClient;
import ru.foodmanager.service.CatalogImportService;

import java.io.ByteArrayInputStream;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = ".+")
class HttpIntegrationTest {
    @LocalServerPort
    int port;
    @Autowired
    ObjectMapper json;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    CatalogImportService importer;
    @Autowired
    ru.foodmanager.repository.CatalogRepository catalog;
    @Autowired
    ru.foodmanager.service.PlanningService planning;
    @Autowired
    ru.foodmanager.service.AccountService accounts;
    @Autowired
    ru.foodmanager.service.ProfileService profiles;
    @Autowired
    ru.foodmanager.service.ReactionService reactions;
    @Autowired
    ru.foodmanager.validation.SchemaContractValidator schemaValidator;
    @MockitoBean
    AutentigoClient autentigo;
    private HttpClient client;
    private String token;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("TEST_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("TEST_DB_USER", "food_test"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("TEST_DB_PASSWORD", ""));
        registry.add("server.servlet.session.cookie.secure", () -> "false");
        registry.add("limits.registration-per-ip", () -> "100");
        registry.add("health.internal.probes", () -> "true");
        registry.add("server.servlet.session.cookie.name", () -> "FOOD_MANAGER_TEST_SESSION");
    }

    @BeforeEach
    void browser() {
        record Identity(UUID id, String password) {}
        var credentials = new java.util.concurrent.ConcurrentHashMap<String, Identity>();
        doAnswer(call -> {
            var identity = new Identity(UUID.randomUUID(), call.getArgument(1));
            if (credentials.putIfAbsent(call.getArgument(0), identity) != null) {
                throw new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "Этот адрес электронной почты уже используется");
            }
            return identity.id();
        }).when(autentigo).register(anyString(), anyString());
        doAnswer(call -> {
            var identity = credentials.get(call.getArgument(0));
            if (identity == null || !identity.password().equals(call.getArgument(1))) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Неверный адрес электронной почты или пароль");
            }
            return identity.id();
        }).when(autentigo).verify(anyString(), anyString());
        client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
    }

    private HttpResponse<String> request(String method, String path, String body, boolean csrf) throws Exception {
        return request(method, path, body, csrf, Map.of());
    }

    private HttpResponse<String> request(String method, String path, String body, boolean csrf, Map<String, String> headers) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1" + path));
        if (csrf) builder.header("X-CSRF-TOKEN", token);
        headers.forEach(builder::header);
        builder.header("Content-Type", "application/json").method(method,
                body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void operatorDraftCrudRollsBackInvalidIngredientsAndRejectsStaleEdits() throws Exception {
        csrf();
        String login = "draft_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20) + "@example.test";
        String credentials = json.writeValueAsString(Map.of("email", login, "password", "local test password 123"));
        var registration = request("POST", "/auth/register", credentials, true);
        assertThat(registration.statusCode()).isEqualTo(201);
        String id = json.readTree(registration.body()).get("id").asText();
        assertThat(request("POST", "/auth/login", credentials, true).statusCode()).isEqualTo(200);
        csrf();
        jdbc.update("UPDATE users SET role='OPERATOR' WHERE id=CAST(? AS uuid)", id);
        assertThat(request("POST", "/auth/login", credentials, true).statusCode()).isEqualTo(200);
        csrf();

        UUID ingredient = jdbc.queryForObject("SELECT id FROM ingredients WHERE active ORDER BY id LIMIT 1", UUID.class);
        var recipe = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree("""
                {"name":"Контрольный черновик","description":"","difficulty":1,"cookMinutes":15,
                 "yieldGrams":200,"portionGrams":100,"kcal":100,"protein":3,"fat":3,"carbs":5,
                 "nutritionBasis":"","imagePath":"","imageAlt":"","imageSource":"","imageLicense":"",
                 "mealTypes":["LUNCH"],"primaryFeedType":"LUNCH","steps":["Первый шаг"],"tagIds":[]}
                """);
        var amounts = recipe.putArray("ingredients");
        var amount = amounts.addObject().put("grams", 200);
        amount.put("ingredientId", UUID.randomUUID().toString());
        String code = login;
        String path = "/admin/dishes";

        var invalid = request("POST", path, json.writeValueAsString(Map.of("code", code, "recipe", recipe)), true);
        assertThat(invalid.statusCode()).as(invalid.body()).isEqualTo(400);
        assertThat(json.readTree(invalid.body()).get("code").asText()).isEqualTo("INVALID_INGREDIENT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dishes WHERE code=?", Integer.class, code)).isZero();

        amount.put("ingredientId", ingredient.toString());
        var created = request("POST", path, json.writeValueAsString(Map.of("code", code, "recipe", recipe)), true);
        assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
        var draft = json.readTree(created.body());
        String dish = path + "/" + draft.get("dishId").asText();
        String version = dish + "/versions/" + draft.at("/version/id").asText();
        assertThat(json.readTree(request("GET", dish, null, false).body()).at("/versions/0/state").asText()).isEqualTo("DRAFT");

        recipe.putArray("steps").add("Исправленный шаг");
        var replaced = request("PUT", version + "?lockVersion=0", json.writeValueAsString(recipe), true);
        assertThat(replaced.statusCode()).as(replaced.body()).isEqualTo(200);
        assertThat(json.readTree(replaced.body()).get("lockVersion").asLong()).isEqualTo(1L);
        assertThat(request("PUT", version + "?lockVersion=0", json.writeValueAsString(recipe), true).statusCode()).isEqualTo(409);
        assertThat(request("DELETE", version + "?lockVersion=1", null, true).statusCode()).isEqualTo(204);
        assertThat(json.readTree(request("GET", dish, null, false).body()).get("versions")).isEmpty();
        jdbc.update("DELETE FROM dishes WHERE code=?", code);
    }

    @Test
    void guestFeedAcceptsMaximumPackedSelectionAndRejectsInvalidBodies() throws Exception {
        var body = new HashMap<String, Object>(Map.of(
                "seed", "0123456789abcdef0123456789abcdef", "limit", 1,
                "guestExpiresAt", Instant.now().plusSeconds(3600).getEpochSecond()));
        var reactions = java.util.stream.LongStream.rangeClosed(1073741312L, 1073741823L)
                .map(key -> key * 4 + 3).boxed().toList();
        body.put("packedReactions", reactions);
        var accepted = request("POST", "/discovery/feed", json.writeValueAsString(body), false);
        assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);
        assertThat(json.readTree(accepted.body()).get("items")).isNotEmpty();

        body.remove("limit");
        var defaultPage = request("POST", "/discovery/feed", json.writeValueAsString(body), false);
        assertThat(defaultPage.statusCode()).as(defaultPage.body()).isEqualTo(200);
        assertThat(json.readTree(defaultPage.body()).get("items")).isNotEmpty();

        body.put("packedReactions", List.of(8));
        var invalid = request("POST", "/discovery/feed", json.writeValueAsString(body), false);
        assertThat(invalid.statusCode()).isEqualTo(400);
        assertThat(json.readTree(invalid.body()).get("code").asText()).isEqualTo("INVALID_GUEST_STATE");

        body.put("packedReactions", List.of(5));
        body.put("guestExpiresAt", Instant.now().minusSeconds(1).getEpochSecond());
        var expired = request("POST", "/discovery/feed", json.writeValueAsString(body), false);
        assertThat(expired.statusCode()).isEqualTo(410);
        assertThat(json.readTree(expired.body()).get("code").asText()).isEqualTo("GUEST_STATE_EXPIRED");

        var oversized = request("POST", "/discovery/feed", json.writeValueAsString(body) + " ".repeat(16384), false);
        assertThat(oversized.statusCode()).isEqualTo(413);
    }

    @Test
    void reportsSessionStatusWithoutCreatingGuestSession() throws Exception {
        var guest = request("GET", "/auth/status", null, false);
        assertThat(guest.statusCode()).isEqualTo(200);
        assertThat(json.readTree(guest.body())).isEqualTo(json.readTree("""
                {"mode":"GUEST"}
                """));
        assertThat(guest.headers().allValues("Set-Cookie")).isEmpty();
        assertThat(guest.headers().firstValue("Cache-Control").orElse("")).contains("no-store");

        account();
        var user = request("GET", "/auth/status", null, false);
        assertThat(user.statusCode()).isEqualTo(200);
        assertThat(json.readTree(user.body())).isEqualTo(json.readTree("""
                {"mode":"USER","onboardingCompleted":true}
                """));
    }

    private String account() throws Exception {
        csrf();
        String credentials = "{\"email\":\"test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20) + "@example.test\",\"password\":\"long password for tests\"}";
        assertThat(request("POST", "/auth/register", credentials, true).statusCode()).isEqualTo(201);
        assertThat(request("POST", "/auth/login", credentials, true).statusCode()).isEqualTo(200);
        csrf();
        assertThat(request("PUT", "/me/profile", "{\"name\":\"Тестовый пользователь\"}", true).statusCode()).isEqualTo(200);
        assertThat(settings(List.of()).statusCode()).isEqualTo(200);
        return credentials;
    }

    private HttpResponse<String> settings(List<String> allergens) throws Exception {
        return request("PUT", "/me/food-settings", json.writeValueAsString(Map.of("allergenIds", allergens, "excludedIngredientIds", List.of(), "preferenceTagIds", List.of(), "onboardingCompleted", true)), true);
    }

    private String date() {
        return LocalDate.now(ZoneId.of("Asia/Yekaterinburg")).toString();
    }

    private HttpResponse<String> generate(int days, String key) throws Exception {
        return request("POST", "/meal-plans/generate", "{\"startDate\":\"" + date() + "\",\"daysCount\":" + days + "}", true, Map.of("Idempotency-Key", key));
    }

    private List<UUID> likeOnePerMeal() throws Exception {
        var dishes = jdbc.queryForList("SELECT DISTINCT ON (m.meal_type) v.dish_id FROM dish_versions v JOIN dish_meal_types m ON m.dish_version_id=v.id WHERE v.state='PUBLISHED' ORDER BY m.meal_type,v.dish_id", UUID.class);
        for (UUID dish : dishes)
            assertThat(request("PUT", "/dishes/" + dish + "/reaction", "{\"reaction\":\"LIKE\"}", true).statusCode()).isEqualTo(200);
        return dishes;
    }

    @Test
    void settingsCountOnlyOwnedSavedMenusAndOnlyChangedHardRestrictions() throws Exception {
        account();
        likeOnePerMeal();
        var menu = json.readTree(generate(7, UUID.randomUUID().toString()).body());
        String plan = menu.at("/plan/id").asText();
        assertThat(request("POST", "/meal-plans/" + plan + "/save", "{\"expectedRevision\":1}", true).statusCode()).isEqualTo(200);
        assertThat(generate(1, UUID.randomUUID().toString()).statusCode()).isEqualTo(201); // Draft does not count.
        var owner = client;
        String ownerToken = token;
        client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        account();
        likeOnePerMeal();
        var foreign = json.readTree(generate(1, UUID.randomUUID().toString()).body());
        assertThat(request("POST", "/meal-plans/" + foreign.at("/plan/id").asText() + "/save", "{\"expectedRevision\":1}", true).statusCode()).isEqualTo(200);
        client = owner;
        token = ownerToken;
        var allergens = jdbc.queryForList("SELECT DISTINCT a.allergen_id FROM meal_plan_items i JOIN dish_ingredients d ON d.dish_version_id=i.dish_version_id JOIN ingredient_allergens a ON a.ingredient_id=d.ingredient_id WHERE i.plan_id=?", UUID.class, UUID.fromString(plan)).stream().map(UUID::toString).toList();
        assertThat(allergens).isNotEmpty();
        var added = json.readTree(settings(allergens).body());
        assertThat(added.get("affectedSavedPlans").asLong()).isEqualTo(1);
        assertThat(added.get("onboardingCompleted").asBoolean()).isTrue();
        var repeated = json.readTree(settings(allergens).body());
        assertThat(repeated.get("affectedSavedPlans").asLong()).isZero();
        assertThat(repeated.get("restrictionsRevision")).isEqualTo(added.get("restrictionsRevision"));
        assertThat(json.readTree(settings(List.of()).body()).get("affectedSavedPlans").asLong()).isEqualTo(1);
        String ingredient = menu.at("/items/0/ingredients/0/ingredientId").asText();
        var body = new LinkedHashMap<String, Object>(Map.of("allergenIds", List.of(), "excludedIngredientIds", List.of(ingredient), "preferenceTagIds", List.of(), "onboardingCompleted", true));
        var exclusion = request("PUT", "/me/food-settings", json.writeValueAsString(body), true);
        assertThat(exclusion.statusCode()).as(exclusion.body()).isEqualTo(200);
        assertThat(json.readTree(exclusion.body()).get("affectedSavedPlans").asLong()).isEqualTo(1);
        body.put("preferenceTagIds", List.of(jdbc.queryForObject("SELECT id FROM tags LIMIT 1", UUID.class).toString()));
        var preference = request("PUT", "/me/food-settings", json.writeValueAsString(body), true);
        assertThat(preference.statusCode()).as(preference.body()).isEqualTo(200);
        assertThat(json.readTree(preference.body()).get("affectedSavedPlans").asLong()).isZero();
    }

    @Test
    void fractionalIntegerFieldsAreRejectedWithoutChangingMenus() throws Exception {
        account();
        likeOnePerMeal();
        long before = jdbc.queryForObject("SELECT count(*) FROM meal_plans", Long.class);
        var fractional = request("POST", "/meal-plans/generate", "{\"startDate\":\"" + date() + "\",\"daysCount\":1.5}", true, Map.of("Idempotency-Key", UUID.randomUUID().toString()));
        assertThat(fractional.statusCode()).as(fractional.body()).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM meal_plans", Long.class)).isEqualTo(before);
        var menu = json.readTree(generate(1, UUID.randomUUID().toString()).body());
        String plan = menu.at("/plan/id").asText();
        String item = menu.at("/items/0/id").asText();
        var patch = request("PATCH", "/meal-plans/" + plan + "/items/" + item, "{\"expectedRevision\":1.5,\"portionGrams\":\"250\"}", true);
        assertThat(patch.statusCode()).as(patch.body()).isEqualTo(400);
        assertThat(json.readTree(request("GET", "/meal-plans/" + plan, null, false).body())).isEqualTo(menu);
        var invalid = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(getClass().getResourceAsStream("/catalog/demo.json"));
        invalid.put("schemaVersion", 1.5);
        assertThat(importer.run(json.writeValueAsBytes(invalid), true, true).valid()).isFalse();
        var decimals = json.readTree(json.writeValueAsString(Map.of("zero", new java.math.BigDecimal("0E-8"), "whole", new java.math.BigDecimal("1E+3"), "tiny", new java.math.BigDecimal("1E-8"))));
        assertThat(decimals.get("zero").asText()).isEqualTo("0.00000000");
        assertThat(decimals.get("whole").asText()).isEqualTo("1000");
        assertThat(decimals.get("tiny").asText()).isEqualTo("0.00000001");
    }

    @Test
    void internalLoopbackProbeReportsApplicationAndDatabaseReady() throws Exception {
        var response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/internal/ready")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.readTree(response.body()).get("status").asText()).isEqualTo("UP");
    }

    @Test
    void diaryRecordsMealsAndShowsDailyAndPeriodTotals() throws Exception {
        account();
        likeOnePerMeal();
        var today = LocalDate.parse(date());
        var generated = json.readTree(generate(2, UUID.randomUUID().toString()).body());
        String plan = generated.at("/plan/id").asText();
        var date = today.plusDays(1);
        var item = generated.at("/items/4");
        String diary = "/plans/" + plan + "/diary";
        String calendar = "/plans/calendar?date=" + date;
        String meal = diary + "/" + item.get("id").asText();
        String version = "version=" + item.get("versionId").asText();
        var updatePortion = request("PATCH", "/meal-plans/" + plan + "/items/" + item.get("id").asText(),
                "{\"expectedRevision\":1,\"portionGrams\":\"125.500\"}", true);
        assertThat(updatePortion.statusCode()).isEqualTo(200);
        var planPage = page("/plans/" + plan);
        assertThat(planPage.statusCode()).as(planPage.body()).isEqualTo(200);
        assertThat(planPage.body()).contains("126 г", "value=\"126\"").doesNotContain("125.500");

        var empty = page(diary);
        assertThat(empty.statusCode()).as(empty.body()).isEqualTo(200);
        assertThat(empty.body()).contains("За этот день пока нет отметок.");
        assertThat(postForm(meal, version + "&grams=2001").statusCode()).isEqualTo(400);
        assertThat(postForm(meal, "version=" + UUID.randomUUID() + "&grams=100").statusCode()).isEqualTo(409);

        var recorded = postForm(meal, version + "&grams=100");
        assertThat(recorded.statusCode()).as(recorded.body()).isEqualTo(302);
        assertThat(recorded.headers().firstValue("Location").orElseThrow()).endsWith(diary + "#day-" + date);
        assertThat(postForm(meal, version + "&grams=100").statusCode()).isEqualTo(302);
        String kcal = new java.math.BigDecimal(item.at("/nutrition100g/kcal").asText()).setScale(1, java.math.RoundingMode.HALF_EVEN)
                .toPlainString().replace('.', ',') + " ккал";
        var updated = page(diary);
        assertThat(updated.statusCode()).as(updated.body()).isEqualTo(200);
        assertThat(updated.body()).contains("Съедено 100 г", kcal);

        var calendarPage = page(calendar);
        assertThat(calendarPage.statusCode()).as(calendarPage.body()).isEqualTo(200);
        assertThat(calendarPage.body()).contains("есть отметки", diary + "#day-" + date, kcal);
        assertThat(postForm(meal + "/clear", version).statusCode()).isEqualTo(302);
        assertThat(page(diary).body()).doesNotContain("Съедено 100 г");
        assertThat(postForm(meal, version + "&grams=125").statusCode()).isEqualTo(302);

        account();
        assertThat(page(diary).statusCode()).isEqualTo(404);
        assertThat(postForm(meal, version + "&grams=155").statusCode()).isEqualTo(404);
        assertThat(page(calendar).body()).doesNotContain(diary).contains("На эту дату нет рационов.");
    }

    @Test
    void shoppingListDownloadsMatchThePageAndRequireOwnership() throws Exception {
        account();
        likeOnePerMeal();
        var generated = json.readTree(generate(1, UUID.randomUUID().toString()).body());
        String path = "/plans/" + generated.at("/plan/id").asText() + "/shopping";
        var shopping = page(path);
        assertThat(shopping.statusCode()).as(shopping.body()).isEqualTo(200);
        assertThat(shopping.body()).contains("format=TXT", "format=DOCX", "format=PDF")
                .doesNotMatch("(?s).*\\d[,.]\\d+ г · .*");

        var txt = download(path, "TXT");
        assertThat(txt.headers().firstValue("Content-Type").orElseThrow()).startsWith("text/plain");
        var text = new String(txt.body(), StandardCharsets.UTF_8);
        assertThat(text).startsWith("\uFEFFСписок покупок").contains("Итого:", "₽");
        String firstIngredient = text.split("\\R")[2].split(" · ")[0];
        assertThat(firstIngredient).isNotBlank();

        var docx = download(path, "DOCX");
        assertThat(docx.headers().firstValue("Content-Type").orElseThrow()).contains("wordprocessingml");
        try (var zip = new ZipInputStream(new ByteArrayInputStream(docx.body()))) {
            assertThat(zip.getNextEntry().getName()).isEqualTo("[Content_Types].xml");
            assertThat(zip.getNextEntry().getName()).isEqualTo("_rels/.rels");
            assertThat(zip.getNextEntry().getName()).isEqualTo("word/document.xml");
            assertThat(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).contains("Список покупок", "Итого:", "₽");
        }

        var pdf = download(path, "PDF");
        assertThat(pdf.headers().firstValue("Content-Type").orElseThrow()).isEqualTo("application/pdf");
        try (var document = Loader.loadPDF(pdf.body())) {
            assertThat(new PDFTextStripper().getText(document)).contains("Список покупок", firstIngredient, "Итого:", "₽");
        }

        account();
        assertThat(page(path + "/export?format=PDF").statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> page(String path) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<String> postForm(String path, String data) throws Exception {
        return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("X-CSRF-TOKEN", token).header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(data)).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<byte[]> download(String path, String format) throws Exception {
        var response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path + "/export?format=" + format))
                        .GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(response.statusCode()).as(new String(response.body(), StandardCharsets.UTF_8)).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Disposition").orElseThrow())
                .isEqualTo("attachment; filename=\"shopping-list." + format.toLowerCase(Locale.ROOT) + "\"");
        return response;
    }

    @Test
    void fullMenuLifecycleIdempotencyRevisionShoppingAndRestrictions() throws Exception {
        account();
        var missing = generate(1, UUID.randomUUID().toString());
        assertThat(missing.statusCode()).as(missing.body()).isEqualTo(422);
        assertThat(json.readTree(missing.body()).at("/details/missingMealTypes")).hasSize(4);
        likeOnePerMeal();
        assertThat(json.readTree(request("GET", "/meal-plans/eligibility", null, false).body()).get("canGenerate").asBoolean()).isTrue();
        String key = UUID.randomUUID().toString();
        var response = generate(7, key);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        var initial = json.readTree(response.body());
        String id = initial.at("/plan/id").asText();
        assertThat(initial.get("items")).hasSize(28);
        assertThat(initial.get("warnings").toString()).contains("REPEATED_DISHES");
        var duplicate = generate(7, key);
        assertThat(duplicate.statusCode()).isEqualTo(200);
        assertThat(json.readTree(duplicate.body()).at("/plan/id").asText()).isEqualTo(id);
        assertThat(generate(1, key).statusCode()).isEqualTo(409);
        var first = initial.get("items").get(0);
        String item = first.get("id").asText();
        String version = first.get("versionId").asText();
        var ingredient = first.get("ingredients").get(0);
        UUID ingredientId = UUID.fromString(ingredient.get("ingredientId").asText());
        var oldPrice = new java.math.BigDecimal(ingredient.get("price100g").asText());
        jdbc.update("INSERT INTO ingredient_prices(id,ingredient_id,price_100g,currency,effective_at,source) VALUES (?, ?, ?, 'RUB',now(),'Integration price')", UUID.randomUUID(), ingredientId, oldPrice.add(java.math.BigDecimal.ONE));
        String patch = "{\"expectedRevision\":1,\"portionGrams\":\"250\"}";
        var patched = request("PATCH", "/meal-plans/" + id + "/items/" + item, patch, true);
        assertThat(patched.statusCode()).as(patched.body()).isEqualTo(200);
        var changed = json.readTree(patched.body());
        assertThat(changed.at("/plan/revision").asInt()).isEqualTo(2);
        var changedFirst = changed.get("items").get(0);
        assertThat(changedFirst.get("portionGrams").asText()).isEqualTo("250.000");
        assertThat(new java.math.BigDecimal(changedFirst.get("ingredients").get(0).get("price100g").asText())).isEqualByComparingTo(oldPrice);
        assertThat(request("PATCH", "/meal-plans/" + id + "/items/" + item, patch, true).statusCode()).isEqualTo(409);
        assertThat(request("PATCH", "/meal-plans/" + id + "/items/" + UUID.randomUUID(), "{\"expectedRevision\":2,\"portionGrams\":250}", true).statusCode()).isEqualTo(404);
        var alternatives = request("GET", "/meal-plans/" + id + "/items/" + item + "/alternatives", null, false);
        assertThat(alternatives.statusCode()).as(alternatives.body()).isEqualTo(200);
        String replacement = json.readTree(alternatives.body()).get("items").get(0).get("id").asText();
        var replaced = request("PATCH", "/meal-plans/" + id + "/items/" + item, "{\"expectedRevision\":2,\"dishId\":\"" + replacement + "\"}", true);
        assertThat(replaced.statusCode()).as(replaced.body()).isEqualTo(200);
        var saved = request("POST", "/meal-plans/" + id + "/save", "{\"expectedRevision\":3}", true);
        assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
        assertThat(json.readTree(saved.body()).at("/plan/state").asText()).isEqualTo("SAVED");
        var shopping = request("GET", "/meal-plans/" + id + "/shopping-list", null, false);
        assertThat(shopping.statusCode()).as(shopping.body()).isEqualTo(200);
        assertThat(new java.math.BigDecimal(json.readTree(shopping.body()).get("totalCost").asText()))
                .isEqualByComparingTo(new java.math.BigDecimal(json.readTree(saved.body()).at("/totals/cost").asText()));
        var allergen = jdbc.queryForList("SELECT DISTINCT ia.allergen_id FROM meal_plan_items mi JOIN dish_ingredients di ON di.dish_version_id=mi.dish_version_id JOIN ingredient_allergens ia ON ia.ingredient_id=di.ingredient_id WHERE mi.plan_id=?", UUID.class, UUID.fromString(id));
        assertThat(allergen).isNotEmpty();
        {
            assertThat(settings(allergen.stream().map(UUID::toString).toList()).statusCode()).isEqualTo(200);
            var conflict = json.readTree(request("GET", "/meal-plans/" + id, null, false).body());
            assertThat(conflict.get("hasConflicts").asBoolean()).isTrue();
            assertThat(request("POST", "/meal-plans/" + id + "/save", "{\"expectedRevision\":4}", true).statusCode()).isEqualTo(422);
        }
        // A different browser/account must never read, change or delete this plan.
        var owner = client;
        String ownerToken = token;
        client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        account();
        assertThat(request("GET", "/meal-plans/" + id, null, false).statusCode()).isEqualTo(404);
        assertThat(request("DELETE", "/meal-plans/" + id + "?expectedRevision=4", null, true).statusCode()).isEqualTo(404);
        assertThat(request("PATCH", "/meal-plans/" + id + "/items/" + item, "{\"expectedRevision\":4,\"portionGrams\":100}", true).statusCode()).isEqualTo(404);
        client = owner;
        token = ownerToken;
        assertThat(request("DELETE", "/meal-plans/" + id + "?expectedRevision=4", null, true).statusCode()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM meal_plan_items WHERE plan_id=?", Integer.class, UUID.fromString(id))).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dish_versions WHERE id=?", Integer.class, UUID.fromString(version))).isEqualTo(1);
    }

    @Test
    void guestFeedPaginatesWithoutSessionAndBindsCursorToSnapshot() throws Exception {
        String seed = "0123456789abcdef0123456789abcdef";
        long expires = Instant.now().plusSeconds(3600).getEpochSecond();
        String path = "/discovery/feed";
        var input = new HashMap<String, Object>(Map.of("seed", seed, "guestExpiresAt", expires, "limit", 4));
        var response = request("POST", path, json.writeValueAsString(input), false);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        assertThat(response.headers().allValues("set-cookie")).isEmpty();
        var firstPage = json.readTree(response.body()).get("items");
        assertThat(firstPage).hasSize(4);
        var first = firstPage.get(0);
        input.put("cursor", first.get("cursorAfter").asText());
        input.put("limit", 1);
        input.put("reactions", List.of(Map.of("discoveryKey", first.get("discoveryKey").asLong(), "state", 2)));
        var continuation = request("POST", path, json.writeValueAsString(input), false);
        assertThat(continuation.statusCode()).as(continuation.body()).isEqualTo(200);
        var next = json.readTree(continuation.body()).get("items").get(0);
        assertThat(next.get("discoveryKey")).isEqualTo(firstPage.get(1).get("discoveryKey"));
        assertThat(next.get("primaryFeedType")).isNotEqualTo(first.get("primaryFeedType"));
        input.put("guestExpiresAt", expires + 1);
        assertThat(request("POST", path, json.writeValueAsString(input), false).statusCode()).isEqualTo(409);
        input.put("guestExpiresAt", Instant.now().minusSeconds(1).getEpochSecond());
        assertThat(request("POST", path, json.writeValueAsString(input), false).statusCode()).isEqualTo(410);

        input.clear();
        input.putAll(Map.of("seed", seed, "guestExpiresAt", expires, "limit", 50));
        var all = json.readTree(request("POST", path, json.writeValueAsString(input), false).body()).get("items");
        String common = all.get(0).get("primaryFeedType").asText();
        var rare = all.get(all.size() - 1);
        assertThat(rare.get("primaryFeedType").asText()).isNotEqualTo(common);
        var reviewed = new ArrayList<Map<String, Object>>();
        for (var card : all) {
            if (!card.get("primaryFeedType").asText().equals(common) && !card.equals(rare))
                reviewed.add(Map.of("discoveryKey", card.get("discoveryKey").asLong(), "state", 1));
        }
        input.put("reactions", reviewed);
        input.put("lastDisplayedType", common);
        input.put("limit", 1);
        var restarted = request("POST", path, json.writeValueAsString(input), false);
        assertThat(restarted.statusCode()).as(restarted.body()).isEqualTo(200);
        assertThat(json.readTree(restarted.body()).at("/items/0/discoveryKey")).isEqualTo(rare.get("discoveryKey"));
    }

    @Test
    void guestImportKeepsAccountDecisionAndReplaysReceipt() throws Exception {
        account();
        var feed = json.readTree(request("GET", "/dishes/feed?limit=2", null, false).body()).get("items");
        var first = feed.get(0);
        var second = feed.get(1);
        String firstId = first.get("id").asText();
        String secondId = second.get("id").asText();
        assertThat(request("PUT", "/dishes/" + firstId + "/reaction", "{\"reaction\":\"SKIP\"}", true).statusCode()).isEqualTo(200);
        UUID key = UUID.randomUUID();
        long expires = Instant.now().plusSeconds(3600).getEpochSecond();
        String body = json.writeValueAsString(Map.of("requestKey", key, "expiresAt", expires, "reactions", List.of(
                Map.of("discoveryKey", first.get("discoveryKey").asLong(), "state", 3),
                Map.of("discoveryKey", second.get("discoveryKey").asLong(), "state", 3),
                Map.of("discoveryKey", 1073741823L, "state", 2))));
        String path = "/me/discovery/import-guest";
        var result = request("POST", path, body, true);
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        var report = json.readTree(result.body());
        assertThat(report.get("added").asInt()).isEqualTo(1);
        assertThat(report.get("existing").asInt()).isEqualTo(1);
        assertThat(report.at("/reasons/unknown").asInt()).isEqualTo(1);
        var history = json.readTree(request("GET", "/me/reactions?reaction=SKIP", null, false).body()).get("items");
        assertThat(history.get(0).get("id").asText()).isEqualTo(firstId);
        var favorites = json.readTree(request("GET", "/favorites", null, false).body()).get("items");
        assertThat(favorites).hasSize(1);
        assertThat(favorites.get(0).get("id").asText()).isEqualTo(secondId);
        assertThat(request("DELETE", "/dishes/" + secondId + "/reaction", null, true).statusCode()).isEqualTo(204);
        String packed = json.writeValueAsString(Map.of("requestKey", key, "expiresAt", expires, "packedReactions", List.of(
                first.get("discoveryKey").asLong() * 4 + 3,
                second.get("discoveryKey").asLong() * 4 + 3,
                1073741823L * 4 + 2)));
        assertThat(json.readTree(request("POST", path, packed, true).body())).isEqualTo(report);
        assertThat(json.readTree(request("GET", "/favorites", null, false).body()).get("items")).isEmpty();
        String changed = body.replace(Long.toString(expires), Long.toString(expires + 1));
        assertThat(request("POST", path, changed, true).statusCode()).isEqualTo(409);
    }

    @Test
    void accountFeedRestartRotatesCategoryAndKeepsCursorWhenEarlierReactionChanges() throws Exception {
        account();
        var prior = json.readTree(request("GET", "/dishes/feed?limit=1", null, false).body()).get("items").get(0);
        String reaction = "/dishes/" + prior.get("id").asText() + "/reaction";
        assertThat(request("PUT", reaction, "{\"reaction\":\"LIKE\"}", true).statusCode()).isEqualTo(200);
        String restart = json.writeValueAsString(Map.of("limit", 1, "lastDisplayedType", prior.get("primaryFeedType").asText()));
        var response = request("POST", "/discovery/feed", restart, false);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        var page = json.readTree(response.body());
        assertThat(page.get("items").get(0).get("primaryFeedType")).isNotEqualTo(prior.get("primaryFeedType"));
        String next = "/dishes/feed?limit=50&cursor=" + page.get("nextCursor").asText();
        var expected = json.readTree(request("GET", next, null, false).body()).get("items");
        assertThat(expected).isNotEmpty();
        assertThat(request("PUT", reaction, "{\"reaction\":\"SKIP\"}", true).statusCode()).isEqualTo(200);
        var edited = request("GET", next, null, false);
        assertThat(edited.statusCode()).as(edited.body()).isEqualTo(200);
        assertThat(json.readTree(edited.body()).get("items")).isEqualTo(expected);
        assertThat(request("DELETE", reaction, null, true).statusCode()).isEqualTo(204);
        var undone = request("GET", next, null, false);
        assertThat(undone.statusCode()).as(undone.body()).isEqualTo(200);
        assertThat(json.readTree(undone.body()).get("items")).isEqualTo(expected);
    }

    @Test
    void favoritesReactionsCursorAndHardExclusions() throws Exception {
        account();
        var response = request("GET", "/dishes/feed?limit=1", null, false);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        var feed = json.readTree(response.body());
        String dish = feed.get("items").get(0).get("id").asText();
        String cursor = feed.get("nextCursor").asText();
        assertThat(feed.get("items").get(0).get("cursorAfter").asText()).isEqualTo(cursor);
        byte[] alteredCursor = Base64.getUrlDecoder().decode(cursor);
        alteredCursor[alteredCursor.length - 1] ^= 1;
        String invalidCursor = Base64.getUrlEncoder().withoutPadding().encodeToString(alteredCursor);
        assertThat(request("GET", "/dishes/feed?cursor=" + invalidCursor, null, false).statusCode()).isEqualTo(409);
        var expectedRemainder = json.readTree(request("GET", "/dishes/feed?limit=50&cursor=" + cursor, null, false).body()).get("items");
        assertThat(request("PUT", "/favorites/" + dish, null, true).statusCode()).isEqualTo(200);
        var continued = request("GET", "/dishes/feed?limit=1&cursor=" + cursor, null, false);
        assertThat(continued.statusCode()).as(continued.body()).isEqualTo(200);
        var nextPage = json.readTree(continued.body());
        assertThat(nextPage.get("catalogRevision")).isEqualTo(feed.get("catalogRevision"));
        assertThat(nextPage.get("discoveryRevision").asLong()).isEqualTo(feed.get("discoveryRevision").asLong() + 1);
        assertThat(nextPage.get("items").get(0).get("id")).isEqualTo(expectedRemainder.get(0).get("id"));
        var remainingAfterNext = json.readTree(request("GET", "/dishes/feed?limit=50&cursor="
                + nextPage.get("nextCursor").asText(), null, false).body()).get("items");
        assertThat(remainingAfterNext.size()).isEqualTo(expectedRemainder.size() - 1);
        for (int i = 0; i < remainingAfterNext.size(); i++)
            assertThat(remainingAfterNext.get(i).get("id")).isEqualTo(expectedRemainder.get(i + 1).get("id"));
        var fav = json.readTree(request("GET", "/favorites", null, false).body()).get("items");
        assertThat(fav).hasSize(1);
        assertThat(fav.get(0).get("reaction").asText()).isEqualTo("LIKE");
        assertThat(request("DELETE", "/favorites/" + dish, null, true).statusCode()).isEqualTo(204);
        assertThat(json.readTree(request("GET", "/me/reactions?reaction=LIKE", null, false).body()).get("items")).hasSize(1);
        assertThat(request("PUT", "/favorites/" + dish, null, true).statusCode()).isEqualTo(200);
        assertThat(request("PUT", "/dishes/" + dish + "/reaction", "{\"reaction\":\"SKIP\"}", true).statusCode()).isEqualTo(200);
        assertThat(json.readTree(request("GET", "/favorites", null, false).body()).get("items")).isEmpty();
        assertThat(request("DELETE", "/dishes/" + dish + "/reaction", null, true).statusCode()).isEqualTo(204);
        assertThat(settings(List.of("00000000-0000-0000-0000-000000000002")).statusCode()).isEqualTo(200);
        assertThat(request("GET", "/dishes/feed?cursor=" + cursor, null, false).statusCode()).isEqualTo(409);
        var dishes = json.readTree(request("GET", "/dishes/feed?limit=50", null, false).body()).get("items");
        for (var d : dishes) {
            UUID version = UUID.fromString(d.get("versionId").asText());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM dish_ingredients di JOIN ingredient_allergens ia ON ia.ingredient_id=di.ingredient_id WHERE di.dish_version_id=? AND ia.allergen_id='00000000-0000-0000-0000-000000000002'", Integer.class, version)).isZero();
        }
        assertThat(request("GET", "/ingredients?q=молоко&limit=50", null, false).statusCode()).isEqualTo(200);
    }

    @Test
    void schemaDriftIsRejectedEvenWhenMigrationHistoryIsUnchanged() {
        jdbc.execute("ALTER TABLE user_profiles ALTER COLUMN name DROP NOT NULL");
        try {
            assertThatThrownBy(schemaValidator::validate).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("user_profiles.name").hasMessageContaining("required=true");
            new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                    .withBean(JdbcTemplate.class, () -> jdbc).withBean(ObjectMapper.class, () -> json)
                    .withUserConfiguration(ru.foodmanager.validation.SchemaContractValidator.class)
                    .run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class)
                                .hasStackTraceContaining("user_profiles.name");
                    });
        } finally {
            jdbc.execute("ALTER TABLE user_profiles ALTER COLUMN name SET NOT NULL");
        }
        schemaValidator.validate();
    }

    @Test
    void possibleAllergenTracesExcludeFeedAndConflictWithSavedMenu() throws Exception {
        account();
        likeOnePerMeal();
        var generated = generate(1, UUID.randomUUID().toString());
        assertThat(generated.statusCode()).as(generated.body()).isEqualTo(201);
        var plan = json.readTree(generated.body());
        String planId = plan.at("/plan/id").asText();
        UUID ingredient = UUID.fromString(plan.at("/items/0/ingredients/0/ingredientId").asText());
        UUID allergen = UUID.randomUUID();
        jdbc.update("INSERT INTO allergens(id,code,name) VALUES (?,?,?)", allergen, "TEST_" + allergen.toString().replace("-", "").substring(0, 12), "Тест возможных следов");
        try {
            jdbc.update("INSERT INTO ingredient_allergens(ingredient_id,allergen_id,presence) VALUES (?,?,'MAY_CONTAIN')", ingredient, allergen);
            var guestDetail = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/v1/discovery/dishes/" + plan.at("/items/0/dishId").asText()))
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(guestDetail.statusCode()).as(guestDetail.body()).isEqualTo(200);
            assertThat(guestDetail.headers().allValues("set-cookie")).isEmpty();
            assertThat(json.readTree(guestDetail.body()).get("allergens").toString())
                    .contains("\"name\":\"Тест возможных следов\"", "\"presence\":\"MAY_CONTAIN\"");
            assertThat(settings(List.of(allergen.toString())).statusCode()).isEqualTo(200);
            assertThat(request("GET", "/discovery/dishes/" + plan.at("/items/0/dishId").asText(), null, false).statusCode()).isEqualTo(404);
            var feed = json.readTree(request("GET", "/dishes/feed?limit=50", null, false).body()).get("items");
            for (var dish : feed)
                assertThat(jdbc.queryForObject("SELECT count(*) FROM dish_ingredients WHERE dish_version_id=? AND ingredient_id=?", Integer.class, UUID.fromString(dish.get("versionId").asText()), ingredient)).isZero();
            var historical = json.readTree(request("GET", "/meal-plans/" + planId, null, false).body());
            assertThat(historical.get("hasConflicts").asBoolean()).isTrue();
            assertThat(request("POST", "/meal-plans/" + planId + "/save", "{\"expectedRevision\":1}", true).statusCode()).isEqualTo(422);
        } finally {
            settings(List.of());
            jdbc.update("DELETE FROM ingredient_allergens WHERE allergen_id=?", allergen);
            jdbc.update("DELETE FROM allergens WHERE id=?", allergen);
        }
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void catalogUpdatePreservesCompatiblePrimaryFeedType() throws Exception {
        var document = (com.fasterxml.jackson.databind.node.ObjectNode)
                json.readTree(getClass().getResourceAsStream("/catalog/demo.json"));
        var dish = (com.fasterxml.jackson.databind.node.ObjectNode) document.withArray("dishes").get(0);
        String code = dish.get("code").asText();
        dish.put("code", "unclassified_test_recipe");
        dish.putArray("mealTypes").add("BREAKFAST").add("DINNER");
        var unclassified = importer.run(json.writeValueAsBytes(document), true, true);
        assertThat(unclassified.valid()).isFalse();
        assertThat(unclassified.errors()).anyMatch(message -> message.contains("primaryFeedType"));
        dish.put("code", code);
        dish.putArray("mealTypes").add("BREAKFAST").add("DINNER");
        dish.put("primaryFeedType", "DINNER");
        assertThat(importer.run(json.writeValueAsBytes(document), false, true).valid()).isTrue();
        String primarySql = "SELECT primary_feed_type FROM dishes WHERE code=?";
        assertThat(jdbc.queryForObject(primarySql, String.class, code)).isEqualTo("DINNER");

        dish.remove("primaryFeedType");
        dish.put("name", "Название обновлённой версии");
        assertThat(importer.run(json.writeValueAsBytes(document), false, true).valid()).isTrue();
        assertThat(jdbc.queryForObject(primarySql, String.class, code)).isEqualTo("DINNER");

        dish.putArray("mealTypes").add("BREAKFAST");
        assertThat(importer.run(json.writeValueAsBytes(document), false, true).valid()).isTrue();
        jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
        assertThat(jdbc.queryForObject(primarySql, String.class, code)).isEqualTo("BREAKFAST");
    }

    @Test
    void importerDryRunIdempotencyAndValidation() throws Exception {
        byte[] bytes = getClass().getResourceAsStream("/catalog/demo.json").readAllBytes();
        int before = jdbc.queryForObject("SELECT count(*) FROM dish_versions", Integer.class);
        var dry = importer.run(bytes, true, true);
        assertThat(dry.valid()).isTrue();
        assertThat(dry.alreadyImported()).isTrue();
        assertThat(importer.run(bytes, false, true).alreadyImported()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dish_versions", Integer.class)).isEqualTo(before);
        var tree = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(bytes);
        ((com.fasterxml.jackson.databind.node.ObjectNode) tree.get("dishes").get(0)).put("difficulty", 6);
        var bad = importer.run(json.writeValueAsBytes(tree), false, true);
        assertThat(bad.valid()).isFalse();
        assertThat(bad.errors().toString()).contains("difficulty");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dish_versions", Integer.class)).isEqualTo(before);
        assertThat(importer.run(bytes, true, false).valid()).isFalse();
        var invalidCases = new LinkedHashMap<String, java.util.function.Consumer<com.fasterxml.jackson.databind.node.ObjectNode>>();
        invalidCases.put("unreviewed composition", c -> ((com.fasterxml.jackson.databind.node.ObjectNode) c.withArray("ingredients").get(0)).put("allergenReviewed", false));
        invalidCases.put("missing price", c -> ((com.fasterxml.jackson.databind.node.ObjectNode) c.withArray("ingredients").get(0)).putNull("price100g"));
        invalidCases.put("unknown allergen", c -> ((com.fasterxml.jackson.databind.node.ObjectNode) c.withArray("ingredients").get(0)).set("allergens", json.createObjectNode().put("NOT_IN_REFERENCE", "CONTAINS")));
        invalidCases.put("unknown ingredient", c -> ((com.fasterxml.jackson.databind.node.ObjectNode) c.withArray("dishes").get(0).get("ingredients").get(0)).put("ingredient", "not_in_reference"));
        invalidCases.put("zero mass", c -> ((com.fasterxml.jackson.databind.node.ObjectNode) c.withArray("dishes").get(0).get("ingredients").get(0)).put("grams", 0));
        invalidCases.put("missing image", c -> ((com.fasterxml.jackson.databind.node.ObjectNode) c.withArray("dishes").get(0)).put("imagePath", "/images/missing_test_photo.jpg"));
        for (var invalid : invalidCases.entrySet()) {
            var candidate = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(bytes);
            invalid.getValue().accept(candidate);
            assertThat(importer.run(json.writeValueAsBytes(candidate), true, true).valid()).as(invalid.getKey()).isFalse();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dish_versions", Integer.class)).isEqualTo(before);
    }

    @Test
    void concurrentDuplicateGenerationCreatesOnePlan() throws Exception {
        account();
        likeOnePerMeal();
        String key = UUID.randomUUID().toString();
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/meal-plans/generate"))
                .header("Content-Type", "application/json").header("X-CSRF-TOKEN", token).header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString("{\"startDate\":\"" + date() + "\",\"daysCount\":7}"));
        var request = builder.build();
        var a = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        var b = client.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        var ar = a.get();
        var br = b.get();
        assertThat(List.of(ar.statusCode(), br.statusCode())).containsExactlyInAnyOrder(200, 201);
        assertThat(json.readTree(ar.body()).at("/plan/id").asText()).isEqualTo(json.readTree(br.body()).at("/plan/id").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM meal_plans WHERE request_key=?", Integer.class, UUID.fromString(key))).isEqualTo(1);
    }

    @Test
    void rejectsLargeBodiesAndProvidesTraceId() throws Exception {
        var result = request("POST", "/auth/register", "{\"email\":\"" + "x".repeat(70_000) + "\"}", false);
        assertThat(result.statusCode()).isEqualTo(413);
        assertThat(result.headers().firstValue("X-Trace-Id").orElseThrow()).isEqualTo(json.readTree(result.body()).get("traceId").asText());
    }

    @Test
    void concurrentEditsCannotOverwriteAndItemMustBelongToPlan() throws Exception {
        account();
        likeOnePerMeal();
        var a = json.readTree(generate(1, UUID.randomUUID().toString()).body());
        var b = json.readTree(generate(1, UUID.randomUUID().toString()).body());
        String id = a.at("/plan/id").asText(), item = a.get("items").get(0).get("id").asText(), foreign = b.get("items").get(0).get("id").asText();
        for (String route : List.of("/recipe", "/alternatives"))
            assertThat(request("GET", "/meal-plans/" + id + "/items/" + foreign + route, null, false).statusCode()).isEqualTo(404);
        assertThat(request("PATCH", "/meal-plans/" + id + "/items/" + foreign, "{\"expectedRevision\":1,\"portionGrams\":100}", true).statusCode()).isEqualTo(404);
        var requests = new ArrayList<java.util.concurrent.CompletableFuture<HttpResponse<String>>>();
        for (int mass : List.of(100, 500)) {
            var req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/meal-plans/" + id + "/items/" + item))
                    .header("Content-Type", "application/json").header("X-CSRF-TOKEN", token)
                    .method("PATCH", HttpRequest.BodyPublishers.ofString("{\"expectedRevision\":1,\"portionGrams\":" + mass + "}")).build();
            requests.add(client.sendAsync(req, HttpResponse.BodyHandlers.ofString()));
        }
        var first = requests.get(0).get();
        var second = requests.get(1).get();
        assertThat(List.of(first.statusCode(), second.statusCode())).containsExactlyInAnyOrder(200, 409);
        var current = json.readTree(request("GET", "/meal-plans/" + id, null, false).body());
        assertThat(current.at("/plan/revision").asInt()).isEqualTo(2);
        var winner = json.readTree((first.statusCode() == 200 ? first : second).body());
        assertThat(current.get("items")).isEqualTo(winner.get("items"));
    }

    @Test
    void invalidMutationsDoNotChangePlanAndSavedRepeatIsIdempotent() throws Exception {
        account();
        likeOnePerMeal();
        var created = json.readTree(generate(1, UUID.randomUUID().toString()).body());
        String id = created.at("/plan/id").asText(), item = created.get("items").get(0).get("id").asText(), dish = created.get("items").get(0).get("dishId").asText();
        assertThat(request("POST", "/meal-plans/generate", "{\"startDate\":\"" + date() + "\",\"daysCount\":1}", true).statusCode()).isEqualTo(400);
        assertThat(request("PATCH", "/meal-plans/" + id + "/items/" + item, "{\"expectedRevision\":1,\"portionGrams\":200,\"dishId\":\"" + dish + "\"}", true).statusCode()).isEqualTo(400);
        assertThat(request("PATCH", "/meal-plans/" + id + "/items/" + item, "{\"expectedRevision\":1,\"portionGrams\":0}", true).statusCode()).isEqualTo(400);
        assertThat(request("PATCH", "/meal-plans/" + id + "/items/" + item, "{\"expectedRevision\":1,\"portionGrams\":2001}", true).statusCode()).isEqualTo(400);
        assertThat(json.readTree(request("GET", "/meal-plans/" + id, null, false).body()).at("/plan/revision").asInt()).isEqualTo(1);
        var saved = request("POST", "/meal-plans/" + id + "/save", "{\"expectedRevision\":1}", true);
        assertThat(saved.statusCode()).isEqualTo(200);
        var repeat = request("POST", "/meal-plans/" + id + "/save", "{\"expectedRevision\":2}", true);
        assertThat(repeat.statusCode()).isEqualTo(200);
        assertThat(json.readTree(repeat.body()).at("/plan/revision").asInt()).isEqualTo(2);
    }

    @Test
    void failedLoginWindowReturns429AndRetryAfter() throws Exception {
        csrf();
        String credentials = "{\"email\":\"missing_" + UUID.randomUUID().toString().replace("-", "").substring(0, 16) + "@example.test\",\"password\":\"incorrect password 123\"}";
        for (int i = 0; i < 5; i++)
            assertThat(request("POST", "/auth/login", credentials, true).statusCode()).isEqualTo(401);
        var limited = request("POST", "/auth/login", credentials, true);
        assertThat(limited.statusCode()).isEqualTo(429);
        assertThat(Integer.parseInt(limited.headers().firstValue("Retry-After").orElseThrow())).isBetween(1, 901);
        assertThat(json.readTree(limited.body()).get("code").asText()).isEqualTo("RATE_LIMITED");
    }

    @Test
    void operatorMetricsAreNotExposedToRegularUsers() throws Exception {
        var credentials = account();
        likeOnePerMeal();
        assertThat(generate(1, UUID.randomUUID().toString()).statusCode()).isEqualTo(201);
        var metricsUrl = URI.create("http://localhost:" + port + "/actuator/metrics/food_manager.generation");
        assertThat(client.send(HttpRequest.newBuilder(metricsUrl).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(403);
        UUID id = UUID.fromString(json.readTree(request("GET", "/me", null, false).body()).get("id").asText());
        jdbc.update("UPDATE users SET role='OPERATOR' WHERE id=?", id);
        assertThat(request("POST", "/auth/login", credentials, true).statusCode()).isEqualTo(200);
        csrf();
        var result = client.send(HttpRequest.newBuilder(metricsUrl).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).as(result.body()).isEqualTo(200);
        assertThat(json.readTree(result.body()).get("name").asText()).isEqualTo("food_manager.generation");
        var ready = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/actuator/health/readiness")).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(ready.statusCode()).isEqualTo(200);
        assertThat(json.readTree(ready.body()).get("status").asText()).isEqualTo("UP");
    }

    @Test
    void databaseCannotPersistAnAuthenticatedSessionForDeletedAccount() {
        UUID session = UUID.randomUUID();
        assertThatThrownBy(() -> jdbc.update("INSERT INTO spring_session(primary_id,session_id,creation_time,last_access_time,max_inactive_interval,expiry_time,principal_name) VALUES (?, ?, 1, 1, 3600, 9999999999999, ?)",
                session.toString(), session.toString(), UUID.randomUUID().toString())).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void referenceCatalogHasOneHundredActiveRecipesAndCanBuildAWeek() throws Exception {
        var bytes = getClass().getResourceAsStream("/catalog/reference-100.json").readAllBytes();
        var dry = importer.run(bytes, true, true);
        assertThat(dry.valid()).as(dry.errors().toString()).isTrue();
        var result = importer.run(bytes, false, true);
        assertThat(result.valid()).as(result.errors().toString()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dishes WHERE active", Integer.class)).isEqualTo(100);
        var world = catalog.load(Instant.now());
        var active = world.current().values().stream().filter(r -> r.active()).toList();
        assertThat(active).hasSize(100);
        assertThat(active.stream().map(ru.foodmanager.repository.CatalogRepository.Recipe::imagePath).distinct()).hasSize(14);
        for (var recipe : active) {
            assertThat(recipe.imagePath()).startsWith("/images/photos/");
            assertThat(recipe.imageAlt()).startsWith("Фото похожего блюда");
            assertThat(recipe.nutritionBasis()).contains("Автор:", "Лицензия:", "https://commons.wikimedia.org/");
        }
        for (var meal : ru.foodmanager.model.MealType.values())
            assertThat(active.stream().filter(r -> r.mealTypes().contains(meal)).count()).isGreaterThanOrEqualTo(20);
        String email = UUID.randomUUID() + "@example.test";
        accounts.register(email, "long password for tests");
        UUID user = accounts.authenticate(email, "long password for tests").id();
        profiles.update(user, "Каталог 100", null, null);
        profiles.settings(user, Set.of(), Set.of(), Set.of(), true);
        for (var meal : ru.foodmanager.model.MealType.values()) {
            var r = active.stream().filter(x -> x.mealTypes().contains(meal)).findFirst().orElseThrow();
            reactions.react(user, r.dishId(), "LIKE", null);
        }
        var generated = planning.generate(user, LocalDate.now(ZoneId.of("Asia/Yekaterinburg")), 7, UUID.randomUUID()).view();
        assertThat(generated.items()).hasSize(28);
        assertThat(generated.hasConflicts()).isFalse();
        assertThat(generated.totals().cost()).isPositive();
        assertThat(planning.shopping(user, generated.plan().id()).items()).isNotEmpty();
        assertThat(importer.run(bytes, false, true).alreadyImported()).isTrue();
        // A catalog-wide price refresh must not publish identical recipe versions or rewrite old snapshots.
        long versionCount = jdbc.queryForObject("SELECT count(*) FROM dish_versions", Long.class);
        var snapshot = generated.items().getFirst().ingredients().getFirst();
        String code = jdbc.queryForObject("SELECT code FROM ingredients WHERE id=?", String.class, snapshot.ingredientId());
        var refreshed = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(bytes);
        for (var product : refreshed.withArray("ingredients"))
            if (product.get("code").asText().equals(code)) {
                var changed = (com.fasterxml.jackson.databind.node.ObjectNode) product;
                changed.put("price100g", snapshot.price100g().add(java.math.BigDecimal.TEN));
                changed.put("priceEffectiveAt", Instant.now().toString());
                changed.put("priceSource", "Integration price-only refresh");
            }
        var priceImport = importer.run(json.writeValueAsBytes(refreshed), false, true);
        assertThat(priceImport.valid()).as(priceImport.errors().toString()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM dish_versions", Long.class)).isEqualTo(versionCount);
        var preserved = planning.read(user, generated.plan().id());
        assertThat(preserved.totals().cost()).isEqualByComparingTo(generated.totals().cost());
        assertThat(preserved.items().getFirst().ingredients()).isEqualTo(generated.items().getFirst().ingredients());
        var current = catalog.load(Instant.now()).versions().get(generated.items().getFirst().versionId());
        assertThat(current.ingredients().stream().filter(i -> i.id().equals(snapshot.ingredientId())).findFirst().orElseThrow().price100g())
                .isEqualByComparingTo(snapshot.price100g().add(java.math.BigDecimal.TEN));
    }

    @Test
    void snapshotWriteFailureRollsBackEntirePlan() throws Exception {
        account();
        likeOnePerMeal();
        String key = UUID.randomUUID().toString();
        jdbc.execute("CREATE FUNCTION test_fail_snapshot() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN RAISE EXCEPTION 'injected test failure'; END $$");
        jdbc.execute("CREATE TRIGGER test_snapshot_failure BEFORE INSERT ON plan_item_ingredients FOR EACH ROW EXECUTE FUNCTION test_fail_snapshot()");
        try {
            assertThat(generate(7, key).statusCode()).isEqualTo(500);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM meal_plans WHERE request_key=?", Integer.class, UUID.fromString(key))).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM meal_plan_items i LEFT JOIN meal_plans p ON p.id=i.plan_id WHERE p.id IS NULL", Integer.class)).isZero();
        } finally {
            jdbc.execute("DROP TRIGGER test_snapshot_failure ON plan_item_ingredients");
            jdbc.execute("DROP FUNCTION test_fail_snapshot()");
        }
        assertThat(generate(7, key).statusCode()).isEqualTo(201);
    }

    @Test
    void historicalSourcesRemainDistinctForSameIngredientAndPriceDate() throws Exception {
        account();
        likeOnePerMeal();
        var initial = json.readTree(generate(7, UUID.randomUUID().toString()).body());
        UUID plan = UUID.fromString(initial.at("/plan/id").asText());
        String ingredient = initial.at("/items/0/ingredients/0/ingredientId").asText();
        var matching = new ArrayList<String>();
        for (var item : initial.get("items"))
            for (var row : item.get("ingredients"))
                if (row.get("ingredientId").asText().equals(ingredient)) matching.add(item.get("id").asText());
        assertThat(matching).hasSizeGreaterThanOrEqualTo(2);
        var expected = Map.of(matching.get(0), "Исторический источник: e\u0301", matching.get(1), "Исторический источник: \u00e9");
        expected.forEach((item, source) -> assertThat(jdbc.update(
                "UPDATE plan_item_ingredients SET price_source=? WHERE item_id=? AND ingredient_id=?",
                source, UUID.fromString(item), UUID.fromString(ingredient))).isEqualTo(1));
        var response = request("GET", "/meal-plans/" + plan, null, false);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        var read = json.readTree(response.body());
        assertThat(read.get("totals")).isEqualTo(initial.get("totals"));
        for (var item : read.get("items"))
            if (expected.containsKey(item.get("id").asText()))
                for (var row : item.get("ingredients"))
                    if (row.get("ingredientId").asText().equals(ingredient))
                        assertThat(row.get("priceSource").asText()).isEqualTo(expected.get(item.get("id").asText()));
    }

    @Test
    void newPublicationPreservesOldMenuRecipeAndTotals() throws Exception {
        account();
        likeOnePerMeal();
        var original = json.readTree(generate(1, UUID.randomUUID().toString()).body());
        String id = original.at("/plan/id").asText();
        String feedCursor = json.readTree(request("GET", "/dishes/feed?limit=1", null, false).body())
                .at("/items/0/cursorAfter").asText();
        var tree = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(getClass().getResourceAsStream("/catalog/demo.json"));
        var firstItem = original.get("items").get(0);
        String changedCode = jdbc.queryForObject("SELECT code FROM dishes WHERE id=?", String.class, UUID.fromString(firstItem.get("dishId").asText()));
        for (var d : tree.get("dishes"))
            if (d.get("code").asText().equals(changedCode))
                ((com.fasterxml.jackson.databind.node.ObjectNode) d).put("name", "Новая тестовая версия " + UUID.randomUUID().toString().substring(0, 8));
        UUID previous = jdbc.queryForObject("SELECT v.id FROM dish_versions v JOIN dishes d ON d.id=v.dish_id WHERE d.code=? AND v.state='PUBLISHED'", UUID.class, changedCode);
        var imported = importer.run(json.writeValueAsBytes(tree), false, true);
        assertThat(imported.valid()).isTrue();
        assertThat(request("GET", "/dishes/feed?cursor=" + feedCursor, null, false).statusCode()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT state FROM dish_versions WHERE id=?", String.class, previous)).isEqualTo("RETIRED");
        var preserved = json.readTree(request("GET", "/meal-plans/" + id, null, false).body());
        assertThat(preserved.get("totals")).isEqualTo(original.get("totals"));
        assertThat(preserved.get("items")).isEqualTo(original.get("items"));
        var historicalRecipe = request("GET", "/meal-plans/" + id + "/items/" + firstItem.get("id").asText() + "/recipe", null, false);
        assertThat(historicalRecipe.statusCode()).as(historicalRecipe.body()).isEqualTo(200);
        var oldRecipe = json.readTree(historicalRecipe.body());
        assertThat(oldRecipe.get("name")).isEqualTo(firstItem.get("name"));
        assertThat(oldRecipe.get("nutrition100g")).isEqualTo(firstItem.get("nutrition100g"));
    }

    private void csrf() throws Exception {
        var result = request("GET", "/auth/csrf", null, false);
        assertThat(result.statusCode()).isEqualTo(200);
        token = json.readTree(result.body()).get("csrfToken").asText();
    }

    @Test
    void simultaneousRegistrationDefersLocalProfileUntilSignInAndCannotAssignRole() throws Exception {
        csrf();
        var other = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        String otherToken = json.readTree(other.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/csrf")).GET().build(), HttpResponse.BodyHandlers.ofString()).body()).get("csrfToken").asText();
        String login = "race_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20) + "@example.test";
        String body = json.writeValueAsString(Map.of("email", login, "password", "simultaneous registration password"));
        var first = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/register")).header("Content-Type", "application/json").header("X-CSRF-TOKEN", token).POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var second = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/auth/register")).header("Content-Type", "application/json").header("X-CSRF-TOKEN", otherToken).POST(HttpRequest.BodyPublishers.ofString(body.replace(login, login.toUpperCase(Locale.ROOT)))).build();
        var a = client.sendAsync(first, HttpResponse.BodyHandlers.ofString());
        var b = other.sendAsync(second, HttpResponse.BodyHandlers.ofString());
        var ar = a.get();
        var br = b.get();
        assertThat(List.of(ar.statusCode(), br.statusCode())).containsExactlyInAnyOrder(201, 409);
        assertThat(json.readTree(ar.statusCode() == 409 ? ar.body() : br.body()).get("code").asText()).isEqualTo("EMAIL_TAKEN");
        UUID id = UUID.fromString(json.readTree(ar.statusCode() == 201 ? ar.body() : br.body()).get("id").asText());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE id=?", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profiles WHERE user_id=?", Integer.class, id)).isZero();
        assertThat(request("POST", "/auth/register", body.substring(0, body.length() - 1) + ",\"role\":\"OPERATOR\"}", true).statusCode()).isEqualTo(400);
        assertThat(request("POST", "/auth/login", body, true).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM user_profiles WHERE user_id=?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE id=?", String.class, id)).isEqualTo("USER");
    }

    @Test
    void loginRotatesSessionAndExpiredSessionCannotReadPersonalData() throws Exception {
        csrf();
        String login = "expiry_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20) + "@example.test";
        String body = json.writeValueAsString(Map.of("email", login, "password", "session expiry test password"));
        assertThat(request("POST", "/auth/register", body, true).statusCode()).isEqualTo(201);
        var cookies = (CookieManager) client.cookieHandler().orElseThrow();
        String before = cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("FOOD_MANAGER_TEST_SESSION")).findFirst().orElseThrow().getValue();
        var loggedIn = request("POST", "/auth/login", body, true);
        assertThat(loggedIn.statusCode()).isEqualTo(200);
        String user = json.readTree(loggedIn.body()).get("id").asText();
        String after = cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals("FOOD_MANAGER_TEST_SESSION")).findFirst().orElseThrow().getValue();
        assertThat(after).isNotEqualTo(before);
        var oldSession = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/me"))
                .header("Cookie", "FOOD_MANAGER_TEST_SESSION=" + before).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertThat(oldSession.statusCode()).isEqualTo(401);
        assertThat(request("GET", "/me", null, false).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT max_inactive_interval FROM spring_session WHERE principal_name=?", Integer.class, user)).isEqualTo(3600);
        assertThat(jdbc.update("UPDATE spring_session SET last_access_time=0,expiry_time=0 WHERE principal_name=?", user)).isEqualTo(1);
        assertThat(request("GET", "/me", null, false).statusCode()).isEqualTo(401);
    }

    @Test
    void accountSessionProfileAndCsrfLifecycle() throws Exception {
        assertThat(request("GET", "/me", null, false).statusCode()).isEqualTo(401);
        csrf();
        String login = "test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20) + "@example.test";
        String credentials = "{\"email\":\"" + login + "\",\"password\":\"a long password 123\"}";
        assertThat(request("POST", "/auth/register", credentials, false).statusCode()).isEqualTo(403);
        var registered = request("POST", "/auth/register", credentials, true);
        assertThat(registered.statusCode()).as(registered.body()).isEqualTo(201);
        var duplicate = request("POST", "/auth/register", credentials, true);
        assertThat(duplicate.statusCode()).isEqualTo(409);
        assertThat(json.readTree(duplicate.body()).get("code").asText()).isEqualTo("EMAIL_TAKEN");
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM information_schema.columns
                WHERE table_schema = current_schema() AND table_name = 'users' AND column_name IN ('login', 'email', 'password_hash')
                """, Integer.class)).isZero();
        assertThat(request("POST", "/auth/login", credentials, true).statusCode()).isEqualTo(200);
        assertThat(request("GET", "/me", null, false).statusCode()).isEqualTo(200);
        // Authentication rotates CSRF, so the old token must fail.
        assertThat(request("PUT", "/me/profile", "{\"name\":\"Иван\"}", true).statusCode()).isEqualTo(403);
        csrf();
        var profile = request("PUT", "/me/profile", "{\"name\":\"Иван\",\"heightCm\":\"180.0\"}", true);
        assertThat(profile.statusCode()).as(profile.body()).isEqualTo(200);
        assertThat(json.readTree(profile.body()).get("heightCm").asText()).isEqualTo("180.0");
        var settings = request("PUT", "/me/food-settings",
                "{\"allergenIds\":[\"00000000-0000-0000-0000-000000000002\"],\"excludedIngredientIds\":[],\"preferenceTagIds\":[],\"onboardingCompleted\":true}", true);
        assertThat(settings.statusCode()).as(settings.body()).isEqualTo(200);
        assertThat(json.readTree(settings.body()).get("restrictionsRevision").asLong()).isEqualTo(2);
        assertThat(json.readTree(request("GET", "/me", null, false).body()).get("onboardingCompleted").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM spring_session WHERE principal_name IS NOT NULL", Integer.class)).isPositive();
        var loggedOut = request("POST", "/auth/logout", null, true);
        assertThat(loggedOut.statusCode()).isEqualTo(204);
        assertThat(loggedOut.headers().allValues("Set-Cookie")).anyMatch(value -> value.startsWith("FOOD_MANAGER_TEST_SESSION="));
        assertThat(loggedOut.headers().allValues("Set-Cookie")).noneMatch(value -> value.startsWith("SESSION="));
        assertThat(request("GET", "/me", null, false).statusCode()).isEqualTo(401);
    }

    @Test
    void cannotCompleteOnboardingWithoutNameAndUnknownReferencesRollback() throws Exception {
        csrf();
        String credentials = "{\"email\":\"test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20) + "@example.test\",\"password\":\"a long password 123\"}";
        assertThat(request("POST", "/auth/register", credentials, true).statusCode()).isEqualTo(201);
        assertThat(request("POST", "/auth/login", credentials, true).statusCode()).isEqualTo(200);
        csrf();
        assertThat(request("PUT", "/me/food-settings", "{\"allergenIds\":[],\"excludedIngredientIds\":[],\"preferenceTagIds\":[],\"onboardingCompleted\":true}", true).statusCode()).isEqualTo(400);
        assertThat(request("PUT", "/me/food-settings", "{\"allergenIds\":[\"ffffffff-ffff-ffff-ffff-ffffffffffff\"],\"excludedIngredientIds\":[],\"preferenceTagIds\":[],\"onboardingCompleted\":false}", true).statusCode()).isEqualTo(400);
        var unchanged = json.readTree(request("GET", "/me", null, false).body());
        assertThat(unchanged.get("restrictionsRevision").asLong()).isEqualTo(1);
        assertThat(unchanged.get("allergenIds")).isEmpty();
    }

    @Test
    void deletingAccountInvalidatesAllBrowserSessions() throws Exception {
        csrf();
        String login = "test_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20) + "@example.test";
        String credentials = "{\"email\":\"" + login + "\",\"password\":\"a long password 123\"}";
        assertThat(request("POST", "/auth/register", credentials, true).statusCode()).isEqualTo(201);
        assertThat(request("POST", "/auth/login", credentials, true).statusCode()).isEqualTo(200);
        UUID id = UUID.fromString(json.readTree(request("GET", "/me", null, false).body()).get("id").asText());
        var firstBrowser = client;
        client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
        csrf();
        assertThat(request("POST", "/auth/login", credentials, true).statusCode()).isEqualTo(200);
        csrf();
        assertThat(request("DELETE", "/me", "{\"email\":\"" + login + "\",\"currentPassword\":\"wrong password 123\"}", true).statusCode()).isEqualTo(401);
        assertThat(request("GET", "/me", null, false).statusCode()).isEqualTo(200);
        assertThat(request("DELETE", "/me", "{\"email\":\"" + login + "\",\"currentPassword\":\"a long password 123\"}", true).statusCode()).isEqualTo(204);
        assertThat(request("GET", "/me", null, false).statusCode()).isEqualTo(401);
        client = firstBrowser;
        assertThat(request("GET", "/me", null, false).statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE id=?", Integer.class, id)).isZero();
    }
}
