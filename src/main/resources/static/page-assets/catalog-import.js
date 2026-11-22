const upload = document.querySelector("#catalog-upload");
const check = upload.querySelector("button[type=submit]");
const publish = document.querySelector("#publish-catalog");
const statusLine = document.querySelector("#import-status");
const errors = document.querySelector("#import-errors");
let verified = null;

upload.addEventListener("change", () => {
    verified = null;
    publish.disabled = true;
    statusLine.textContent = "";
    errors.replaceChildren();
});
upload.addEventListener("submit", event => {
    event.preventDefault();
    void send(true);
});
publish.addEventListener("click", () => { if (verified) void send(false); });

async function send(dryRun) {
    if (check.disabled) return;
    const data = dryRun ? new FormData(upload) : verified;
    const token = data.get("_csrf");
    data.delete("_csrf");
    data.set("dryRun", String(dryRun));
    check.disabled = publish.disabled = true;
    upload.querySelectorAll("input:not([type=hidden])").forEach(input => { input.disabled = true; });
    statusLine.textContent = dryRun ? "Проверяем файл…" : "Публикуем каталог…";
    errors.replaceChildren();
    try {
        const response = await fetch(upload.action, {
            method: "POST", body: data,
            headers: {"X-CSRF-TOKEN": token || upload.querySelector('input[name="_csrf"]').value},
            signal: AbortSignal.timeout(30000),
        });
        const report = await response.json().catch(() => null);
        if (!report) throw new Error(`Не удалось загрузить каталог (HTTP ${response.status}).`);
        for (const error of report.errors ?? []) {
            const item = document.createElement("li");
            item.textContent = error;
            errors.append(item);
        }
        if (!report.valid) {
            verified = null;
            statusLine.textContent = report.message || "Исправьте ошибки в файле.";
            return;
        }
        verified = dryRun && !report.alreadyImported ? data : null;
        const result = report.alreadyImported ? "Этот файл уже импортирован." : dryRun ? "Файл прошёл проверку." : "Каталог опубликован.";
        statusLine.textContent = `${result} Ингредиентов: ${report.ingredientCount}. Блюд: ${report.dishCount}.`;
    } catch (error) {
        if (dryRun) verified = null;
        statusLine.textContent = error.message;
    } finally {
        check.disabled = false;
        publish.disabled = !verified;
        upload.querySelectorAll("input:not([type=hidden])").forEach(input => { input.disabled = false; });
    }
}
