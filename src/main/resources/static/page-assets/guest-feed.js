import {clearGuest, readGuest, saveGuest} from "./guest.js";
import {linkSources} from "./source-links.js";

const element = id => document.getElementById(id);
const account = document.querySelector("main").dataset.mode === "account";
const card = element("dish-card");
const status = element("feed-status");
const notice = element("guest-notice");
const retry = element("retry-feed");
const photo = element("dish-photo");
const dialog = element("recipe");
const categories = {BREAKFAST: "Завтрак", LUNCH: "Обед", SNACK: "Перекус", DINNER: "Ужин"};
const nutritionNumber = new Intl.NumberFormat("ru-RU", {maximumFractionDigits: 1});
const channel = typeof BroadcastChannel === "undefined" ? null : new BroadcastChannel("mp_guest_v1");
const feedPageSize = 4;
let guest, persistent, current, cursor, lastType, expiryTimer, requestGeneration = 0, saving = false;
let recipeOpener = null;

dialog.addEventListener("close", () => {
    const opener = recipeOpener;
    recipeOpener = null;
    if (opener?.isConnected && !opener.disabled) requestAnimationFrame(() => opener.focus());
});

const lock = operation => navigator.locks ? navigator.locks.request("mp_guest_v1", operation) : Promise.resolve(operation());
const expired = state => state.expiresAt * 1000 <= Date.now();

if (!account) {
    const access = element("guest-access");
    for (const link of document.querySelectorAll('nav[aria-label="Основная навигация"] a')) {
        if (!["/plans", "/favorites", "/history", "/profile"].includes(link.getAttribute("href"))) continue;
        link.addEventListener("click", event => {
            if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
            event.preventDefault();
            access.hidden = false;
            element("stay-in-feed").focus();
        });
    }
    element("stay-in-feed").addEventListener("click", () => {
        access.hidden = true;
        element("open-recipe").focus();
    });
}

function updateGuest(next) {
    if (guest?.seed !== next.seed) {
        cursor = null;
        lastType = null;
        dialog.close();
    }
    guest = next;
    clearTimeout(expiryTimer);
    expiryTimer = setTimeout(renewIfExpired, Math.max(0, guest.expiresAt * 1000 - Date.now()) + 1);
}

async function renewIfExpired() {
    if (!guest || !expired(guest)) return;
    const renewed = await lock(() => {
        if (!expired(guest)) return false;
        const {state} = readGuest();
        persistent = saveGuest(state);
        updateGuest(state);
        notice.textContent = persistent ? "Гостевые данные за последние 3 дня очищены."
            : "Гостевые данные за последние 3 дня очищены. Сохранение отключено браузером; после закрытия страницы выбор исчезнет.";
        if (persistent) channel?.postMessage("changed");
        return true;
    });
    if (renewed) await load();
}

async function request(path, body, method = body === undefined ? "GET" : "POST") {
    const options = {signal: AbortSignal.timeout(15000)};
    if (method !== "GET") {
        options.method = method;
        options.headers = {"Content-Type": "application/json"};
        if (path !== "/discovery/feed") {
            try {
                const response = await fetch("/api/v1/auth/csrf", {signal: options.signal});
                if (!response.ok) throw new Error("Token request failed");
                const {csrfToken, headerName} = await response.json();
                if (typeof csrfToken !== "string" || !csrfToken ||
                    typeof headerName !== "string" || !headerName)
                    throw new Error("Invalid token response");
                options.headers[headerName] = csrfToken;
            } catch (error) {
                throw new Error(options.signal.aborted
                    ? "Сервер долго отвечает. Повторите запрос."
                    : "Не удалось подготовить сохранение. Повторите запрос.", {cause: error});
            }
        }
        if (body !== undefined) options.body = JSON.stringify(body);
    }
    let response;
    try {
        response = await fetch("/api/v1" + path, options);
    } catch (error) {
        throw new Error(options.signal.aborted
            ? "Сервер долго отвечает. Повторите запрос."
            : "Не удалось связаться с сервером. Проверьте соединение и повторите запрос.", {cause: error});
    }
    let result = null;
    if (response.status !== 204) {
        try {
            result = await response.json();
        } catch (error) {
            throw new Error("Сервер вернул неполный ответ. Повторите запрос.", {cause: error});
        }
    }
    if (!response.ok) throw Object.assign(new Error(result?.message || "Не удалось выполнить запрос"), {
        code: result?.code, status: response.status, traceId: result?.traceId,
        retryAfter: Number(response.headers.get("Retry-After") || result?.details?.retryAfterSeconds),
    });
    return result;
}

async function load() {
    const generation = ++requestGeneration;
    const snapshot = guest;
    dialog.close();
    current = null;
    card.hidden = true;
    retry.hidden = true;
    status.textContent = "Загружаем блюда…";
    const body = account ? {cursor: cursor ?? null, lastDisplayedType: lastType ?? null, limit: feedPageSize} : {
        seed: snapshot.seed, guestExpiresAt: snapshot.expiresAt, cursor: cursor ?? null,
        lastDisplayedType: lastType ?? null, limit: feedPageSize,
        packedReactions: [...snapshot.choices].map(([discoveryKey, state]) => discoveryKey * 4 + state),
    };
    try {
        let page;
        try {
            page = await request("/discovery/feed", body);
        } catch (error) {
            if (error.code !== "FEED_CHANGED" || !body.cursor) throw error;
            if (generation !== requestGeneration) return;
            cursor = null;
            page = await request("/discovery/feed", {...body, cursor: null});
        }
        if (generation !== requestGeneration) return;
        if (page.mode !== (account ? "account" : "guest")) { location.reload(); return; }
        if (!account && (guest.seed !== snapshot.seed || guest.expiresAt !== snapshot.expiresAt ||
            guest.choices.has(page.items[0]?.discoveryKey))) {
            await load();
            return;
        }
        if (!account && expired(snapshot)) { await renewIfExpired(); return; }
        cursor = page.resumeCursor ?? cursor;
        current = page.items[0];
        if (current && account) current = {...current, dish: current};
        if (!current) {
            status.textContent = page.emptyReason === "NO_ELIGIBLE_DISHES"
                ? "Подходящих блюд пока нет." : "Все доступные блюда просмотрены.";
            return;
        }
        const dish = current.dish;
        photo.onerror = () => {
            photo.onerror = null;
            photo.src = "/images/lunch.svg";
            element("photo-caption").hidden = true;
        };
        photo.src = dish.imagePath;
        photo.alt = dish.imageAlt;
        element("photo-caption").hidden = !dish.imagePath.startsWith("/images/photos/");
        element("dish-name").textContent = dish.name;
        element("dish-category").textContent = categories[current.primaryFeedType];
        const {kcal, protein, fat, carbs} = dish.nutrition100g;
        element("dish-kcal").textContent = `${nutritionNumber.format(kcal)} ккал`;
        element("dish-protein").textContent = `${nutritionNumber.format(protein)} г`;
        element("dish-fat").textContent = `${nutritionNumber.format(fat)} г`;
        element("dish-carbs").textContent = `${nutritionNumber.format(carbs)} г`;
        status.textContent = "";
        card.hidden = false;
        lastType = current.primaryFeedType;
        // Warm images from the same page. Card data is fetched again from cursorAfter after a reaction.
        for (const upcoming of page.items.slice(1)) {
            const preview = new Image();
            preview.fetchPriority = "low";
            preview.src = (account ? upcoming : upcoming.dish).imagePath;
        }
    } catch (error) {
        if (generation !== requestGeneration) return;
        if (error.code === "AUTH_REQUIRED" && account) { location.reload(); return; }
        if (error.code === "GUEST_DISCOVERY_DISABLED") { location.assign("/login"); return; }
        status.textContent = "Не удалось загрузить блюда.";
        notice.textContent = error.traceId ? `${error.message} · Код обращения: ${error.traceId}` : error.message;
        retry.hidden = false;
        if (error.status === 429 && Number.isFinite(error.retryAfter) && error.retryAfter > 0) {
            retry.disabled = true;
            setTimeout(() => { retry.disabled = false; }, Math.min(error.retryAfter, 3600) * 1000);
        }
    }
}

async function choose(choice) {
    if (!current || saving) return;
    const selected = current;
    saving = true;
    try {
        if (account) {
            if (choice === 3) await request("/favorites/" + selected.dish.id, undefined, "PUT");
            else await request("/dishes/" + selected.dish.id + "/reaction", {reaction: choice === 1 ? "SKIP" : "LIKE"}, "PUT");
            cursor = selected.cursorAfter;
            await load();
            return;
        }
        const changed = await lock(() => {
            const latest = persistent ? readGuest().state : guest;
            if (latest.seed !== guest.seed || expired(latest)) {
                const next = expired(latest) ? readGuest().state : latest;
                persistent = saveGuest(next);
                updateGuest(next);
                notice.textContent = "Гостевой набор обновился. Повторите действие.";
                return true;
            }
            if (latest.choices.has(selected.discoveryKey)) {
                updateGuest(latest);
                return true;
            }
            if (latest.choices.size >= 512) {
                notice.textContent = "Достигнут предел гостевого выбора. Войдите, чтобы продолжить.";
                return false;
            }
            const next = {...latest, choices: new Map(latest.choices).set(selected.discoveryKey, choice)};
            persistent = saveGuest(next);
            cursor = selected.cursorAfter;
            lastType = selected.primaryFeedType;
            updateGuest(next);
            if (persistent) channel?.postMessage("changed");
            else notice.textContent = "Сохранение отключено браузером; после закрытия страницы выбор исчезнет.";
            return true;
        });
        if (changed) await load();
    } catch (error) {
        if (error.code === "AUTH_REQUIRED" && account) location.reload();
        else notice.textContent = error instanceof TypeError
            ? "Нет соединения. Повторите действие." : error.message || "Не удалось сохранить выбор. Повторите действие.";
    } finally {
        saving = false;
    }
}

function fillList(id, values) {
    element(id).replaceChildren(...values.map(text => {
        const item = document.createElement("li");
        item.textContent = text;
        return item;
    }));
}

element("open-recipe").addEventListener("click", async () => {
    if (!current) return;
    const {dish} = current;
    const generation = requestGeneration;
    // Touch browsers don't necessarily focus a button when it is tapped.
    // Set the dialog's return-focus target explicitly before opening it.
    recipeOpener = element("open-recipe");
    recipeOpener.focus();
    element("recipe-name").textContent = dish.name;
    element("recipe-status").textContent = "Открываем рецепт…";
    element("recipe-description").textContent = "";
    element("recipe-sources").textContent = "";
    fillList("recipe-ingredients", []);
    fillList("recipe-allergens", []);
    fillList("recipe-steps", []);
    dialog.showModal();
    try {
        const result = await request("/discovery/dishes/" + dish.id);
        if (!dialog.open || generation !== requestGeneration) return;
        element("recipe-description").textContent = result.description;
        fillList("recipe-ingredients", result.ingredients.map(item => `${item.name} — ${+item.grams} г`));
        fillList("recipe-allergens", result.allergens.length ? result.allergens.map(item =>
            `${item.name} · ${item.presence === "CONTAINS" ? "содержится" : "может содержаться"}`)
            : ["В справочном составе группы аллергенов не указаны."]);
        fillList("recipe-steps", result.steps);
        linkSources(element("recipe-sources"), result.nutritionBasis);
        element("recipe-status").textContent = "";
    } catch {
        if (dialog.open && generation === requestGeneration) element("recipe-status").textContent = "Не удалось открыть рецепт.";
    }
});

let pointer, suppressClick = false;
card.addEventListener("pointerdown", event => {
    if (!event.isPrimary || event.button !== 0 || event.target.closest("#reactions")) return;
    pointer = {id: event.pointerId, x: event.clientX, y: event.clientY};
    (event.target.closest("button") || card).setPointerCapture(event.pointerId);
});
card.addEventListener("pointercancel", () => { pointer = null; });
card.addEventListener("pointerup", event => {
    if (!pointer || pointer.id !== event.pointerId) return;
    const x = event.clientX - pointer.x;
    const y = event.clientY - pointer.y;
    pointer = null;
    if (Math.max(Math.abs(x), Math.abs(y)) <= 12) return;
    suppressClick = true;
    setTimeout(() => { suppressClick = false; }, 0);
    if (Math.abs(x) > 90 && Math.abs(x) > Math.abs(y) * 1.25) void choose(x > 0 ? 2 : 1);
});
card.addEventListener("click", event => {
    if (suppressClick) { event.preventDefault(); event.stopPropagation(); }
}, true);
for (const button of document.querySelectorAll("[data-choice]"))
    button.addEventListener("click", () => void choose(Number(button.dataset.choice)));
retry.addEventListener("click", load);

let inactive = false;
function resumeFeed() {
    if (!inactive || document.visibilityState !== "visible" || !document.hasFocus()) return;
    inactive = false;
    if (saving || (!account && !guest)) return;
    if (!account) {
        if (expired(guest)) { void renewIfExpired(); return; }
        if (persistent) updateGuest(readGuest().state);
    }
    void load();
}
addEventListener("blur", () => { inactive = true; });
addEventListener("focus", resumeFeed);
document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "hidden") inactive = true;
    else resumeFeed();
});
if (channel) channel.onmessage = () => {
    if (!persistent) return;
    const next = readGuest().state;
    if (next.seed !== guest.seed || next.choices.has(current?.discoveryKey)) {
        updateGuest(next);
        void load();
    } else updateGuest(next);
};

if (!account) await lock(() => {
    const initial = readGuest();
    persistent = saveGuest(initial.state);
    updateGuest(initial.state);
    if (initial.reset) notice.textContent = "Гостевой выбор сброшен.";
    else if (!persistent) notice.textContent = "Сохранение отключено браузером; после закрытия страницы выбор исчезнет.";
    else if (!navigator.locks) notice.textContent = "Одновременный выбор в нескольких вкладках может перезаписать решение.";
});
else setupTransfer();
await load();

function setupTransfer() {
    element("sign-out").addEventListener("submit", async event => {
        event.preventDefault();
        try {
            await request("/auth/logout", undefined, "POST");
            location.assign("/discover");
        } catch (error) {
            notice.textContent = error.message;
        }
    });
    showTransfer(readGuest().state);
}

function showTransfer(snapshot) {
    if (!snapshot.choices.size) return;
    const panel = element("guest-transfer");
    const accept = element("transfer-accept");
    const decline = element("transfer-decline");
    panel.hidden = false;
    const expiry = setTimeout(() => {
        panel.hidden = true;
        notice.textContent = "Гостевые данные за последние 3 дня очищены.";
    }, Math.max(0, snapshot.expiresAt * 1000 - Date.now()));
    async function finish(message, discarded = false) {
        const cleared = await clearGuest(snapshot);
        clearTimeout(expiry);
        panel.hidden = true;
        const current = readGuest().state;
        notice.textContent = cleared || !current.choices.size ? message
            : `${discarded ? "" : message + " "}Проверьте гостевой выбор перед следующим действием.`;
        if (!cleared) showTransfer(current);
    }
    accept.onclick = async () => {
        if (expired(snapshot)) return;
        accept.disabled = decline.disabled = true;
        try {
            const reactions = [...snapshot.choices].sort(([a], [b]) => a - b)
                .map(([discoveryKey, state]) => ({discoveryKey, state}));
            const payload = {expiresAt: snapshot.expiresAt, reactions};
            const hash = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(snapshot.seed + JSON.stringify(payload)));
            const hex = Array.from(new Uint8Array(hash).slice(0, 16), byte => byte.toString(16).padStart(2, "0")).join("");
            const requestKey = [hex.slice(0, 8), hex.slice(8, 12), hex.slice(12, 16), hex.slice(16, 20), hex.slice(20)].join("-");
            const packedReactions = reactions.map(({discoveryKey, state}) => discoveryKey * 4 + state);
            const report = await request("/me/discovery/import-guest", {
                expiresAt: snapshot.expiresAt, packedReactions, requestKey,
            });
            const reasons = [
                [report.reasons.unknown, "не найдены в каталоге"],
                [report.reasons.inactive, "сняты с публикации"],
                [report.reasons.ineligible, "не подходят по настройкам профиля"]
            ].filter(([count]) => count > 0)
                .map(([count, reason]) => `${reason} — ${count}`);
            const details = reasons.length ? ` (${reasons.join(", ")})` : "";
            await finish(`Перенесено: ${report.added}. Уже были в аккаунте: ${report.existing}. Пропущено: ${report.rejected}${details}.`);
            cursor = null;
            await load();
        } catch (error) {
            notice.textContent = error.message;
        } finally {
            accept.disabled = decline.disabled = false;
        }
    };
    decline.onclick = async () => {
        accept.disabled = decline.disabled = true;
        try {
            await finish("Гостевой выбор удалён.", true);
        } catch (error) {
            notice.textContent = error.message;
        } finally {
            accept.disabled = decline.disabled = false;
        }
    };
}
