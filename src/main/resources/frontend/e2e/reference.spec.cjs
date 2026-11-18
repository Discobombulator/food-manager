const {test, expect} = require("@playwright/test");
test.skip(
    process.env.REFERENCE_CATALOG !== "1",
    "Run against a separate server with the 100-recipe reference catalog.",
);
test("100 recipes paginate, explain sources and build a week", async ({
                                                                          page,
                                                                      }, info) => {
    const credentials = {
        login: "reference_" + Date.now(),
        password: "reference catalog password 123",
    };
    let token = (await (await page.request.get("/api/v1/auth/csrf")).json())
        .csrfToken;
    expect(
        (
            await page.request.post("/api/v1/auth/register", {
                data: credentials,
                headers: {"X-CSRF-TOKEN": token},
            })
        ).status(),
    ).toBe(201);
    expect(
        (
            await page.request.post("/api/v1/auth/login", {
                data: credentials,
                headers: {"X-CSRF-TOKEN": token},
            })
        ).status(),
    ).toBe(200);
    token = (await (await page.request.get("/api/v1/auth/csrf")).json())
        .csrfToken;
    expect(
        (
            await page.request.put("/api/v1/me/profile", {
                data: {name: "Каталог 100"},
                headers: {"X-CSRF-TOKEN": token},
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
                headers: {"X-CSRF-TOKEN": token},
            })
        ).status(),
    ).toBe(200);
    const refs = await (await page.request.get("/api/v1/reference-data")).json();
    expect(refs.catalogSize).toBe(100);
    if (process.env.DOCKER_SMOKE === "1") {
        expect(
            (await page.context().cookies()).some(
                (cookie) =>
                    cookie.name === "FOOD_MANAGER_DOCKER_SESSION" && cookie.httpOnly,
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
    expect(all).toHaveLength(100);
    expect(new Set(all.map((d) => d.id)).size).toBe(100);
    expect(all.every(d => /^\/images\/photos\/food_[a-z_]+\.(jpg|png)$/.test(d.imagePath))).toBeTruthy();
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
    await expect(
        page.getByText("Предварительный каталог · 100 блюд.", {exact: false}),
    ).toBeVisible();
    await expect(page.locator(".swipe-card")).toBeVisible();
    await expect(page.locator(".swipe-card .photo-caption")).toHaveText("Фото похожего блюда");
    await expect(page.locator(".swipe-card img")).toHaveJSProperty("complete", true);
    expect(await page.locator(".swipe-card img").evaluate(img => img.naturalWidth)).toBeGreaterThan(0);
    await page.route("**/images/photos/*", route => route.abort());
    await page.reload();
    await expect(page.locator(".swipe-card img")).toHaveAttribute("src", "/images/lunch.svg");
    await expect(page.locator(".swipe-card .photo-caption")).toHaveCount(0);
    await expect(page.locator(".swipe-card h2")).toBeVisible();
    await page.unroute("**/images/photos/*");
    await page.reload();
    await expect(page.locator(".swipe-card .photo-caption")).toHaveText("Фото похожего блюда");
    await page.screenshot({
        path: info.outputPath("reference-feed.png"),
        fullPage: true,
    });
    await page.getByRole("button", {name: "Собрать рацион →"}).click();
    await page.getByRole("button", {name: "Собрать меню →"}).click();
    await expect(
        page.getByRole("heading", {name: "Меню без лишних вопросов"}),
    ).toBeVisible();
    await page.locator(".menu-item .title-button").first().click();
    await expect(page.locator("dialog[open]")).toBeVisible();
    for (const source of await page
        .locator("dialog[open] .ingredients .source-details")
        .all()) {
        await source.locator("summary").click();
    }
    await expect(
        page.locator("dialog[open] .ingredients a").first(),
    ).toBeVisible();
    expect(
        await page.locator("dialog[open] .ingredients").textContent(),
    ).toContain("02.02.2026");
    await page
        .getByText("Источники и основание расчёта", {exact: true})
        .click();
    await expect(
        page.locator("dialog[open] .source-details").last(),
    ).toContainText("USDA");
    await expect(page.locator("dialog[open] .source-details").last()).toContainText("Автор:");
    await expect(page.locator("dialog[open] .source-details").last()).toContainText("Лицензия:");
    const sourceLinks = page
        .locator("dialog[open] .source-details")
        .last()
        .getByRole("link");
    expect(await sourceLinks.count()).toBeGreaterThanOrEqual(2);
    for (const link of await sourceLinks.all()) {
        expect(await link.getAttribute("href")).toMatch(/^https:\/\//);
        await expect(link).toHaveAttribute("target", "_blank");
        await expect(link).toHaveAttribute("rel", "noopener noreferrer");
    }
    const overflow = await page
        .locator("dialog[open]")
        .evaluate((el) => el.scrollWidth > el.clientWidth);
    expect(overflow).toBeFalsy();
    await page.screenshot({
        path: info.outputPath("reference-recipe.png"),
        fullPage: true,
    });
    await page
        .getByRole("button", {name: "Закрыть рецепт", exact: true})
        .click();
    await page.getByRole("button", {name: "Сохранить меню"}).click();
    await expect(
        page.getByText("СОХРАНЁННЫЙ РАЦИОН", {exact: false}),
    ).toBeVisible();
    await page.getByRole("link", {name: "Список покупок ↗"}).click();
    await expect(page.locator(".shopping-list label").first()).toBeVisible();
});
