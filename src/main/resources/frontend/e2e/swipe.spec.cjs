const {test, expect} = require("@playwright/test");

test("photo swipes persist LIKE/SKIP; a photo tap still opens the recipe", async ({page}, info) => {
    let token = "";

    async function api(path, method = "GET", data) {
        const response = await page.request.fetch("/api/v1" + path, {
            method, data, headers: method === "GET" ? {} : {"X-CSRF-TOKEN": token},
        });
        expect(response.ok(), method + " " + path).toBeTruthy();
        return response.json();
    }

    token = (await api("/auth/csrf")).csrfToken;
    const credentials = {
        login: "gesture_" + Date.now() + "_" + info.project.name,
        password: "gesture browser test password"
    };
    await api("/auth/register", "POST", credentials);
    await api("/auth/login", "POST", credentials);
    token = (await api("/auth/csrf")).csrfToken;
    await api("/me/profile", "PUT", {name: "Проверка жестов"});
    await api("/me/food-settings", "PUT", {
        allergenIds: [],
        excludedIngredientIds: [],
        preferenceTagIds: [],
        onboardingCompleted: true
    });
    await page.goto("/discover");
    const photo = page.locator("#open-recipe");
    await expect(photo).toBeVisible();

    async function drag(dx, dy = 0) {
        await photo.scrollIntoViewIfNeeded();
        const box = await photo.boundingBox();
        const x = box.x + box.width / 2, y = box.y + box.height / 2;
        if (info.project.use.hasTouch) {
            const cdp = await page.context().newCDPSession(page);
            await cdp.send("Input.dispatchTouchEvent", {type: "touchStart", touchPoints: [{x, y}]});
            for (let i = 1; i <= 8; i++) await cdp.send("Input.dispatchTouchEvent", {
                type: "touchMove",
                touchPoints: [{x: x + dx * i / 8, y: y + dy * i / 8}]
            });
            await cdp.send("Input.dispatchTouchEvent", {type: "touchEnd", touchPoints: []});
            await cdp.detach();
        } else {
            await page.mouse.move(x, y);
            await page.mouse.down();
            await page.mouse.move(x + dx, y + dy, {steps: 8});
            await page.mouse.up();
        }
    }

    const decisions = new Map();
    for (const [dx, reaction] of [[120, "LIKE"], [-120, "SKIP"]]) {
        await expect(photo).toBeVisible();
        const changed = page.waitForResponse(r => /\/dishes\/[0-9a-f-]+\/reaction$/.test(r.url()) && r.request().method() === "PUT");
        const title = await page.locator("#dish-name").innerText();
        await drag(dx);
        const response = await changed;
        expect(response.status()).toBe(200);
        expect((await response.json()).reaction).toBe(reaction);
        decisions.set(response.url().split("/").at(-2), reaction);
        await expect(page.locator("#dish-name")).not.toHaveText(title);
        await expect(page.locator("dialog[open]")).toHaveCount(0);
    }
    const history = (await api("/me/reactions")).items;
    expect(new Map(history.map(dish => [dish.id, dish.reaction]))).toEqual(decisions);
    await drag(40); // Below the decision threshold; do not accidentally open the recipe.
    await expect(page.locator("dialog[open]")).toHaveCount(0);
    expect((await api("/me/reactions")).items).toHaveLength(2);
    await drag(0, -100); // Scrolling must not create a decision or open the recipe.
    await expect(page.locator("dialog[open]")).toHaveCount(0);
    expect((await api("/me/reactions")).items).toHaveLength(2);
    if (info.project.use.hasTouch) await photo.tap(); else await photo.click();
    await expect(page.locator("dialog[open]")).toHaveCount(1);
    const dialog = page.getByRole("dialog");
    await dialog.locator("summary").click();
    await expect(dialog.locator("details")).toHaveAttribute("open", "");
    const bounds = await dialog.boundingBox();
    const backdropX = bounds.x + bounds.width / 2;
    const backdropY = bounds.y / 2;
    if (info.project.use.hasTouch) await page.touchscreen.tap(backdropX, backdropY);
    else await page.mouse.click(backdropX, backdropY);
    await expect(dialog).toHaveCount(0);
    await expect(photo).toBeFocused();
    await photo.click();
    await page.getByRole("button", {name: "Закрыть рецепт", exact: true}).click();
    await expect(page.locator("dialog[open]")).toHaveCount(0);
});
