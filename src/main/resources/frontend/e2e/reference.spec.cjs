const {test, expect} = require("@playwright/test");
const {dishes} = require("../../catalog/reference-current.json");
test.skip(
    process.env.REFERENCE_CATALOG !== "1",
    "Run against a separate server with the bundled reference catalog.",
);
test("Reference recipes paginate, explain sources and build a week", async ({
                                                                          page,
                                                                      }, info) => {
    const credentials = {
        email: "reference_" + Date.now() + "@example.test",
        password: "reference catalog password 123",
    };
    let csrf = await (await page.request.get("/api/v1/auth/csrf")).json();
    expect(
        (
            await page.request.post("/api/v1/auth/register", {
                data: credentials,
                headers: {[csrf.headerName]: csrf.csrfToken},
            })
        ).status(),
    ).toBe(201);
    expect(
        (
            await page.request.post("/api/v1/auth/login", {
                data: credentials,
                headers: {[csrf.headerName]: csrf.csrfToken},
            })
        ).status(),
    ).toBe(200);
    csrf = await (await page.request.get("/api/v1/auth/csrf")).json();
    expect(
        (
            await page.request.put("/api/v1/me/profile", {
                data: {name: "Справочный каталог"},
                headers: {[csrf.headerName]: csrf.csrfToken},
            })
        ).status(),
    ).toBe(200);
    const settings = {
        allergenIds: [],
        excludedIngredientIds: [],
        preferenceTagIds: [],
        onboardingCompleted: true,
    };
    expect(
        (
            await page.request.put("/api/v1/me/food-settings", {
                data: settings,
                headers: {[csrf.headerName]: csrf.csrfToken},
            })
        ).status(),
    ).toBe(200);
    const refs = await (await page.request.get("/api/v1/reference-data")).json();
    expect(refs.catalogSize).toBe(dishes.length);
    if (process.env.DOCKER_SMOKE === "1") {
        expect(
            (await page.context().cookies()).some(
                (cookie) =>
                    cookie.name === "FOOD_MANAGER_AUTH" && cookie.httpOnly,
            ),
        ).toBeTruthy();
        expect((await page.request.get("/internal/ready")).status()).toBe(404);
    }
    let cursor = null;
    const all = [];
    do {
        const response = await page.request.get(
            "/api/v1/dishes/feed?limit=20" +
            (cursor ? "&cursor=" + encodeURIComponent(cursor) : ""),
        );
        expect(response.status()).toBe(200);
        const p = await response.json();
        all.push(...p.items);
        cursor = p.nextCursor;
    } while (cursor);
    expect(all).toHaveLength(dishes.length);
    expect(new Set(all.map((d) => d.id)).size).toBe(dishes.length);
    expect(all.map(d => d.imagePath).sort()).toEqual(dishes.map(d => d.imagePath).sort());
    expect(
        all.every((d) => d.eligibility.eligible && d.cost100g !== null),
    ).toBeTruthy();
    for (const type of ["BREAKFAST", "LUNCH", "SNACK", "DINNER"]) {
        const d = all.find((d) => d.mealTypes.includes(type));
        expect(d).toBeTruthy();
        expect(
            (
                await page.request.put("/api/v1/dishes/" + d.id + "/reaction", {
                    data: {reaction: "LIKE"},
                    headers: {"X-CSRF-TOKEN": token},
                })
            ).status(),
        ).toBe(200);
    }
    await page.goto("/");
    await expect(page.getByText(`Предварительный каталог · ${dishes.length} блюд.`, {exact: true})).toBeVisible();
    const photo = page.locator("#dish-photo");
    const caption = page.locator("#photo-caption");
    await expect(caption).toBeVisible();
    await expect.poll(() => photo.evaluate(img => img.naturalWidth)).toBeGreaterThan(0);
    await page.route("**/images/photos/*", route => route.abort());
    await page.reload();
    await expect(photo).toHaveAttribute("src", "/images/lunch.svg");
    await expect(caption).toBeHidden();
    await page.unroute("**/images/photos/*");
    await page.reload();
    await expect(caption).toBeVisible();
    await page.screenshot({path: info.outputPath("reference-feed.png"), fullPage: true});
    await page.getByRole("link", {name: "Собрать рацион"}).click();
    await page.getByRole("button", {name: "Собрать рацион", exact: true}).click();
    await expect(page.getByLabel("Порция, г")).toHaveCount(28);
    await page.locator('a[href$="/recipe"]').first().click();
    await expect(page.getByRole("heading", {name: "Приготовление"})).toBeVisible();
    const price = page.locator("li details").first();
    await price.locator("summary").click();
    await expect(price.getByRole("link").first()).toBeVisible();
    const sources = page.locator("main > details").last();
    await sources.locator("summary").click();
    await expect(sources).toContainText("USDA");
    await expect(sources).toContainText("Автор:");
    await expect(sources).toContainText("Лицензия:");
    const links = sources.getByRole("link");
    expect(await links.count()).toBeGreaterThanOrEqual(2);
    for (const link of await links.all()) {
        await expect(link).toHaveAttribute("href", /^https:\/\//);
        await expect(link).toHaveAttribute("target", "_blank");
        await expect(link).toHaveAttribute("rel", "noopener noreferrer");
    }
    expect(await page.evaluate(() => document.documentElement.scrollWidth > innerWidth)).toBeFalsy();
    await page.screenshot({path: info.outputPath("reference-recipe.png"), fullPage: true});
    await page.getByRole("link", {name: "Вернуться к рациону"}).click();
    await page.getByRole("button", {name: "Сохранить рацион"}).click();
    await expect(page.getByRole("button", {name: "Сохранить рацион"})).toHaveCount(0);
    await page.getByRole("link", {name: "Список покупок"}).click();
    await expect(page.locator("main > ul > li").first()).toBeVisible();
});
