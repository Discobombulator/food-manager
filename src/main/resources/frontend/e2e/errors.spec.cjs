const {test, expect} = require("@playwright/test");

async function signedIn(page) {
    const credentials = {
        email: "error_" + Date.now() + "@example.test",
        password: "browser error password 123",
    };
    let csrf = await (await page.request.get("/api/v1/auth/csrf")).json();
    const headers = {[csrf.headerName]: csrf.csrfToken};
    expect(
        (
            await page.request.post("/api/v1/auth/register", {
                data: credentials,
                headers,
            })
        ).status(),
    ).toBe(201);
    expect(
        (
            await page.request.post("/api/v1/auth/login", {
                data: credentials,
                headers,
            })
        ).status(),
    ).toBe(200);
    csrf = await (await page.request.get("/api/v1/auth/csrf")).json();
    expect(
        (
            await page.request.put("/api/v1/me/profile", {
                data: {name: "Проверка сети"},
                headers: {[csrf.headerName]: csrf.csrfToken},
            })
        ).status(),
    ).toBe(200);
    expect(
        (
            await page.request.put("/api/v1/me/food-settings", {
                data: {
                    allergenIds: [],
                    excludedIngredientIds: [],
                    preferenceTagIds: [],
                    onboardingCompleted: true,
                },
                headers: {[csrf.headerName]: csrf.csrfToken},
            })
        ).status(),
    ).toBe(200);
}

test("failed load can retry; 429 waits; failed reaction retains the card", async ({
                                                                                      page,
                                                                                  }) => {
    await signedIn(page);
    let requests = 0;
    await page.route("**/api/v1/discovery/feed", async (route) => {
        requests++;
        if (requests === 1)
            return route.fulfill({
                status: 503,
                contentType: "application/json",
                body: JSON.stringify({
                    code: "SERVICE_UNAVAILABLE",
                    message: "Тестовый сбой",
                    fieldErrors: {},
                    details: {},
                    traceId: "browser-test-trace",
                }),
            });
        if (requests === 2)
            return route.fulfill({
                status: 429,
                contentType: "application/json",
                headers: {"Retry-After": "1"},
                body: JSON.stringify({
                    code: "RATE_LIMITED",
                    message: "Подождите",
                    fieldErrors: {},
                    details: {retryAfterSeconds: 1},
                    traceId: "browser-rate-test",
                }),
            });
        return route.continue();
    });
    await page.goto("/");
    await expect(
        page.getByText("Не удалось загрузить блюда.", {exact: true}),
    ).toBeVisible();
    await expect(page.getByRole("alert")).toContainText("browser-test-trace");
    await page.getByRole("button", {name: "Повторить загрузку"}).click();
    const retry = page.getByRole("button", {name: "Повторить загрузку"});
    await expect(retry).toBeDisabled();
    await expect(retry).toBeEnabled({timeout: 4000});
    expect(requests).toBe(2); // No automatic request loop during the wait.
    await retry.click();
    await expect(
        page.getByRole("button", {name: "Нравится", exact: true}),
    ).toBeVisible();
    const old = await page.locator("#dish-name").innerText();
    await page.route("**/api/v1/dishes/*/reaction", (route) =>
        route.abort("failed"),
    );
    await page.getByRole("button", {name: "Нравится", exact: true}).click();
    await expect(page.getByRole("alert")).toContainText("Не удалось связаться с сервером");
    await expect(page.locator("#dish-name")).toHaveText(old);
    await expect(
        page.getByRole("button", {name: "Нравится", exact: true}),
    ).toBeEnabled();
});
