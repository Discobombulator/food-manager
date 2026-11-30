const form = document.querySelector("form[data-endpoint]");
const status = document.querySelector("#status");

form.addEventListener("submit", async event => {
    event.preventDefault();
    const submit = form.querySelector("button[type=submit]");
    if (submit.disabled) return;
    submit.disabled = true;
    status.textContent = "";
    try {
        const values = new FormData(form);
        const signal = AbortSignal.timeout(20000);
        const tokenResponse = await fetch("/api/v1/auth/csrf", {signal});
        if (!tokenResponse.ok) throw new Error("Не удалось получить токен. Повторите попытку.");
        const {csrfToken, headerName} = await tokenResponse.json();
        const response = await fetch("/api/v1/auth/" + form.dataset.endpoint, {
            method: "POST",
            headers: {"Content-Type": "application/json", [headerName]: csrfToken},
            body: JSON.stringify({email: values.get("email"), password: values.get("password")}),
            signal,
        });
        if (!response.ok) {
            const error = await response.json().catch(() => null);
            throw new Error(error?.message || "Не удалось выполнить запрос.");
        }
        location.assign(form.dataset.endpoint === "register" ? "/login?registered" : "/discover");
    } catch (error) {
        status.textContent = error instanceof TypeError || error.name === "TimeoutError"
            ? "Сервер недоступен. Повторите попытку." : error.message;
    } finally {
        submit.disabled = false;
    }
});

if (new URLSearchParams(location.search).has("registered"))
    status.textContent = "Аккаунт создан. Войдите с вашей электронной почтой и паролем.";
