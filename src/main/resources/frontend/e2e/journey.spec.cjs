const {test, expect} = require("@playwright/test");

test("registration → profile → choices → week → portion → save → shopping → login", async ({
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
    await page.goto("/");
    await expect(
        page.getByRole("heading", {name: "С возвращением"}),
    ).toBeVisible();
    await page.screenshot({
        path: info.outputPath("01-login.png"),
        fullPage: true,
    });
    await page
        .getByRole("button", {name: "Создать аккаунт", exact: true})
        .click();
    const login = "browser_" + Date.now();
    await page.getByLabel("Логин").fill(login);
    await page
        .getByLabel("Пароль", {exact: true})
        .fill("browser test password 123");
    await page
        .getByRole("button", {name: "Создать аккаунт →", exact: true})
        .click();
    await expect(
        page.getByText("Аккаунт создан.", {exact: false}),
    ).toBeVisible();
    await page.getByRole("button", {name: "Войти на кухню →"}).click();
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
    await expect(
        page.getByRole("button", {name: "Нравится блюдо"}),
    ).toBeVisible();
    await page.screenshot({
        path: info.outputPath("02-discover.png"),
        fullPage: true,
    });
    for (let i = 0; i < 100; i++) {
        if (
            await page.getByRole("button", {name: "Собрать рацион →"}).isEnabled()
        )
            break;
        const card = page.locator(".swipe-card");
        const old = await card.getByRole("heading").innerText();
        await page.getByRole("button", {name: "Нравится блюдо"}).click();
        await expect(card.getByRole("heading")).not.toHaveText(old);
    }
    await expect(
        page.getByRole("button", {name: "Собрать рацион →"}),
    ).toBeEnabled();
    await page.getByRole("button", {name: "Собрать рацион →"}).click();
    await page.getByRole("button", {name: "Собрать меню →"}).click();
    await expect(
        page.getByRole("heading", {name: "Меню без лишних вопросов"}),
    ).toBeVisible();
    await expect(page.locator(".menu-item")).toHaveCount(4);
    await page.screenshot({
        path: info.outputPath("03-plan.png"),
        fullPage: true,
    });
    expect(
        await page.evaluate(
            () => document.documentElement.scrollWidth > innerWidth,
        ),
    ).toBeFalsy();
    const first = page.locator(".menu-item").first();
    await first.locator("input").fill("250");
    await first.getByRole("button", {name: "Применить"}).click();
    await expect(first.locator("input")).toHaveValue("250.000");
    await first.getByRole("button", {name: "Заменить ↺"}).click();
    await expect(
        page.getByRole("heading", {name: "Что приготовим вместо?"}),
    ).toBeVisible();
    await page.locator(".alternative").first().click();
    await expect(
        page.getByRole("heading", {name: "Что приготовим вместо?"}),
    ).not.toBeVisible();
    await page.getByRole("button", {name: "Сохранить меню"}).click();
    await expect(
        page.getByText("СОХРАНЁННЫЙ РАЦИОН", {exact: false}),
    ).toBeVisible();
    const planUrl = page.url();
    await page.getByRole("link", {name: "Список покупок ↗"}).click();
    await expect(
        page.getByRole("heading", {name: "Всё для вашей недели"}),
    ).toBeVisible();
    await expect(page.locator(".shopping-list label").first()).toBeVisible();
    await page.screenshot({
        path: info.outputPath("04-shopping.png"),
        fullPage: true,
    });
    const overflow = await page.evaluate(
        () => document.documentElement.scrollWidth > innerWidth,
    );
    expect(overflow).toBeFalsy();
    await page.reload();
    await expect(
        page.getByRole("heading", {name: "Всё для вашей недели"}),
    ).toBeVisible();
    {
        await page.getByRole("button", {name: "Выйти из аккаунта"}).click();
        if (process.env.DOCKER_SMOKE === "1") {
            expect(
                (await page.context().cookies()).find(
                    (cookie) => cookie.name === "SESSION",
                )?.value,
            ).toBe("native-session-sentinel");
        }
        await expect(
            page.getByRole("heading", {name: "С возвращением"}),
        ).toBeVisible();
        await page.getByLabel("Логин").fill(login);
        await page
            .getByLabel("Пароль", {exact: true})
            .fill("browser test password 123");
        await page.getByRole("button", {name: "Войти на кухню →"}).click();
        await expect(
            page.getByRole("heading", {name: "Что вам по вкусу?"}),
        ).toBeVisible();
        await page.goto(planUrl);
        await expect(
            page.getByText("СОХРАНЁННЫЙ РАЦИОН", {exact: false}),
        ).toBeVisible();
    }
    await page.getByRole("link", {name: "Профиль", exact: true}).click();
    await page.getByLabel("Молоко", {exact: true}).check();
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
    await expect(page.locator(".has-conflict").first()).toBeVisible();
    await page.screenshot({
        path: info.outputPath("05-conflict.png"),
        fullPage: true,
    });
    expect(errors).toEqual([]);
});
