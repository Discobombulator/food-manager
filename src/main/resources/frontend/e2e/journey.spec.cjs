const {test, expect} = require("@playwright/test");

test("registration → profile → choices → plan → portion → save → shopping → login", async ({
                                                                                               page,
                                                                                           }, info) => {
    const errors = [];
    if (process.env.DOCKER_SMOKE === "1") {
        await page
            .context()
            .addCookies([
                {
                    name: "SESSION",
                    value: "native-session-sentinel",
                    url: process.env.UI_BASE_URL,
                    httpOnly: true,
                    sameSite: "Lax",
                },
            ]);
    }
    page.on("pageerror", (e) => errors.push(e.message));
    await page.goto("/login");
    await expect(
        page.getByRole("heading", {name: "Войти", exact: true}),
    ).toBeVisible();
    await page.screenshot({
        path: info.outputPath("01-login.png"),
        fullPage: true,
    });
    await page
        .getByRole("link", {name: "Создать аккаунт", exact: true})
        .click();
    const email = "browser_" + Date.now() + "@example.com";
    await page.getByLabel("Электронная почта").fill(email);
    await page
        .getByLabel("Пароль", {exact: true})
        .fill("browser test password 123");
    await page
        .getByRole("button", {name: "Создать аккаунт", exact: true})
        .click();
    await expect(
        page.getByText("Аккаунт создан.", {exact: false}),
    ).toBeVisible();
    await page.getByLabel("Электронная почта").fill(email);
    await page.getByLabel("Пароль", {exact: true}).fill("browser test password 123");
    await page.getByRole("button", {name: "Войти", exact: true}).click();
    await expect(
        page.getByRole("heading", {name: "Давайте подберём ваш вкус"}),
    ).toBeVisible();
    await page.getByLabel("Имя", {exact: true}).fill("Тестовая кухня");
    await page
        .getByRole("button", {name: "Подтвердить и выбрать блюда →"})
        .click();
    await expect(
        page.getByRole("heading", {name: "Что вам по вкусу?"}),
    ).toBeVisible();
    const like = page.getByRole("button", {name: "Нравится", exact: true});
    const name = page.locator("#dish-name");
    await expect(like).toBeVisible();
    const readiness = async () => (await (await page.request.get("/api/v1/meal-plans/eligibility")).json()).canGenerate;
    for (let attempt = 0; attempt < 12 && !(await readiness()); attempt++) {
        const previous = await name.innerText();
        await like.click();
        await expect(name).not.toHaveText(previous);
        await expect(like).toBeVisible();
    }
    expect(await readiness()).toBe(true);
    await page.getByRole("link", {name: "Собрать рацион"}).click();
    await page.getByLabel("Количество дней").fill("1");
    await page.getByRole("button", {name: "Собрать рацион", exact: true}).click();
    await expect(page).toHaveURL(/\/plans\/[0-9a-f-]+$/);
    const planUrl = page.url();
    const portions = page.getByLabel("Порция, г");
    await expect(portions).toHaveCount(4);
    await portions.first().fill("250");
    await page.getByRole("button", {name: "Обновить порцию"}).first().click();
    await expect(portions.first()).toHaveValue("250.000");
    await page.getByRole("link", {name: "Заменить блюдо"}).first().click();
    await expect(page.getByRole("heading", {name: "Заменить блюдо"})).toBeVisible();
    await page.getByRole("button", {name: "Выбрать блюдо"}).first().click();
    await expect(page).toHaveURL(planUrl);
    await page.getByRole("button", {name: "Сохранить рацион"}).click();
    await expect(page.getByRole("button", {name: "Сохранить рацион"})).toHaveCount(0);
    const planId = new URL(planUrl).pathname.split("/").at(-1);
    const shopping = await (await page.request.get("/api/v1/meal-plans/" + planId + "/shopping-list")).json();
    const excludedIngredient = shopping.items[0].name;
    await page.getByRole("link", {name: "Список покупок"}).click();
    await expect(page.getByRole("heading", {name: "Список покупок"})).toBeVisible();
    await expect(page.getByText(excludedIngredient, {exact: false}).first()).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth > innerWidth)).toBeFalsy();
    await page.reload();
    await expect(page.getByRole("heading", {name: "Список покупок"})).toBeVisible();
    await page.goto("/discover");
    await page.getByRole("button", {name: "Выйти из аккаунта"}).click();
    await expect(page.locator("main[data-mode=guest]")).toBeVisible();
    if (process.env.DOCKER_SMOKE === "1") {
        expect((await page.context().cookies()).find(cookie => cookie.name === "SESSION")?.value)
            .toBe("native-session-sentinel");
    }
    await page.getByRole("link", {name: "Войти", exact: true}).click();
    await page.getByLabel("Электронная почта").fill(email);
    await page.getByLabel("Пароль", {exact: true}).fill("browser test password 123");
    await page.getByRole("button", {name: "Войти", exact: true}).click();
    await expect(page.locator("main[data-mode=account]")).toBeVisible();
    await page.goto(planUrl);
    await expect(portions).toHaveCount(4);
    await page.goto("/profile");
    await page.getByRole("group", {name: "Исключённые ингредиенты"}).getByLabel(excludedIngredient, {exact: true}).check();
    await page
        .getByRole("button", {name: "Сохранить настройки", exact: true})
        .click();
    await expect(
        page.getByText("Настройки сохранены.", {exact: false}),
    ).toBeVisible();
    await expect(page.getByText("Затронуто сохранённых меню: 1.", {exact: false})).toBeVisible();
    await page.goto(planUrl);
    await expect(
        page.getByText("В меню есть блюда, которые конфликтуют", {exact: false}),
    ).toBeVisible();
    await expect(page.getByText("Конфликт с ограничениями", {exact: false}).first()).toBeVisible();
    await page.screenshot({
        path: info.outputPath("05-conflict.png"),
        fullPage: true,
    });
    expect(errors).toEqual([]);
});
