const {test, expect} = require("@playwright/test");

test("guest cookie keeps the original deadline and refuses the 513th choice", async ({page}) => {
    await page.goto("/discover");
    const result = await page.evaluate(async () => {
        const store = await import("/page-assets/guest.js");
        const initial = store.readGuest().state;
        const createdAt = initial.createdAt - 71 * 3600;
        const choices = new Map(Array.from({length: 512}, (_, index) => [1073741823 - index, 3]));
        const snapshot = {...initial, choices, createdAt, expiresAt: createdAt + 72 * 3600};
        const saved = store.saveGuest(snapshot);
        const restored = store.readGuest().state;
        const previous = document.cookie;
        choices.set(1, 2);
        const overflow = store.saveGuest(snapshot);
        return {
            saved, overflow, unchanged: document.cookie === previous, count: restored.choices.size,
            expiry: restored.expiresAt, expectedExpiry: snapshot.expiresAt
        };
    });
    expect(result).toMatchObject({saved: true, overflow: false, unchanged: true, count: 512});
    expect(result.expiry).toBe(result.expectedExpiry);
});

test("expiry starts another guest feed and ignores the previous response", async ({page, baseURL}) => {
    const currentSecond = Math.floor(Date.now() / 1000) + 3600;
    const seed = "0123456789abcdef0123456789abcdef";
    await page.clock.install({time: new Date((currentSecond - 10) * 1000)});
    await page.clock.pauseAt(new Date(currentSecond * 1000));
    await page.context().addCookies([{
        name: "mp_guest_v1",
        value: "1." + (currentSecond - 259199) + "." + (currentSecond + 1) + "." + seed + ".AAAApg",
        url: baseURL,
        expires: currentSecond + 1,
    }]);

    let releasePrevious;
    let recordFirst;
    const previous = new Promise(resolve => { releasePrevious = resolve; });
    const firstRequest = new Promise(resolve => { recordFirst = resolve; });
    await page.route("**/api/v1/discovery/feed", async route => {
        const payload = route.request().postDataJSON();
        const old = payload.seed === seed;
        if (old) {
            recordFirst(payload);
            await previous;
        }
        const dish = {
            id: old ? "old" : "new", name: old ? "Устаревшая карточка" : "Новая карточка",
            imagePath: "/images/lunch.svg", imageAlt: "Тест", nutrition100g: {kcal: 1, protein: 1, fat: 1, carbs: 1},
        };
        await route.fulfill({json: {
            mode: "guest", items: [{dish, discoveryKey: old ? 42 : 43, primaryFeedType: "LUNCH", cursorAfter: "after"}],
        }});
    });

    try {
        await page.goto("/discover", {waitUntil: "domcontentloaded"});
        expect((await firstRequest).packedReactions).toEqual([166]);
        await page.clock.runFor(1002);
        await expect(page.locator("#dish-name")).toHaveText("Новая карточка");
        const resumed = page.waitForResponse(response => response.url().endsWith("/api/v1/discovery/feed") && response.request().postDataJSON()?.seed === seed);
        releasePrevious();
        await (await resumed).finished();
        await page.clock.runFor(16);
        await expect(page.locator("#dish-name")).toHaveText("Новая карточка");
    } finally {
        releasePrevious();
    }
});
