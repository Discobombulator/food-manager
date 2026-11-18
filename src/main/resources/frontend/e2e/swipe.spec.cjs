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
    const initial = (await api("/dishes/feed?limit=2")).items;
    expect(initial).toHaveLength(2);
    await page.goto("/#discover");
    const photo = page.locator(".swipe-card .card-photo");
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

    for (const [index, dx, reaction] of [[0, 120, "LIKE"], [1, -120, "SKIP"]]) {
        const changed = page.waitForResponse(r => r.url().includes("/dishes/" + initial[index].id + "/reaction") && r.request().method() === "PUT");
        const title = await page.locator(".swipe-card h2").innerText();
        await drag(dx);
        const response = await changed;
        expect(response.status()).toBe(200);
        expect((await response.json()).reaction).toBe(reaction);
        await expect(page.locator(".swipe-card h2")).not.toHaveText(title);
        await expect(page.locator("dialog[open]")).toHaveCount(0);
    }
    const history = (await api("/me/reactions")).items;
    expect(history.find(d => d.id === initial[0].id).reaction).toBe("LIKE");
    expect(history.find(d => d.id === initial[1].id).reaction).toBe("SKIP");
    await drag(40); // Below the decision threshold; do not accidentally open the recipe.
    await expect(page.locator("dialog[open]")).toHaveCount(0);
    expect((await api("/me/reactions")).items).toHaveLength(2);
    await drag(0, -100); // Scrolling must not create a decision or open the recipe.
    await expect(page.locator("dialog[open]")).toHaveCount(0);
    expect((await api("/me/reactions")).items).toHaveLength(2);
    if (info.project.use.hasTouch) await photo.tap(); else await photo.click();
    await expect(page.locator("dialog[open]")).toHaveCount(1);
    await page.getByRole("button", {name: "Закрыть рецепт", exact: true}).click();
    await expect(page.locator("dialog[open]")).toHaveCount(0);
});
