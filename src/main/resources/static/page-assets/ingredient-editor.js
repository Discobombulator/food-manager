const editor = document.querySelector("#ingredient-fields");
const base = "/api/v1/admin/ingredients";
const id = editor.dataset.id;
const path = id ? `${base}/${id}` : base;

function submit(form, method, url, makeBody, onSuccess) {
    form.addEventListener("submit", async event => {
        event.preventDefault();
        const data = new FormData(form);
        const fields = form.querySelector("fieldset");
        const status = form.querySelector("[role=status]");
        fields.disabled = true;
        status.textContent = "Сохраняем…";
        try {
            const response = await fetch(url, {
                method,
                headers: {"Content-Type": "application/json", "X-CSRF-TOKEN": data.get("_csrf")},
                body: makeBody ? JSON.stringify(makeBody(data)) : undefined
            });
            if (!response.ok) {
                const error = await response.json().catch(() => ({}));
                const details = Object.entries(error.fieldErrors ?? {})
                    .map(([field, message]) => `${field}: ${message}`).join(". ");
                throw new Error(details || error.message || `Действие не выполнено (HTTP ${response.status}).`);
            }
            await onSuccess(response);
        } catch (error) {
            status.textContent = error.message;
            fields.disabled = false;
        }
    });
}

submit(editor, id ? "PUT" : "POST", path, data => {
    const fields = {
        name: data.get("name"),
        nutritionSource: data.get("nutritionSource"),
        active: data.has("active"),
        allergenReviewed: data.has("allergenReviewed"),
        allergens: Object.fromEntries([...data]
            .filter(([key, value]) => key.startsWith("allergen:") && value)
            .map(([key, value]) => [key.slice("allergen:".length), value]))
    };
    for (const key of ["kcal", "protein", "fat", "carbs"]) fields[key] = data.get(key);
    return id ? fields : {code: data.get("code"), fields};
}, async response => {
    const result = await response.json();
    location.assign(`/admin/ingredients/${result.ingredient.id}`);
});

if (id) {
    submit(document.querySelector("#ingredient-price"), "POST", `${path}/prices`, data => ({
        amount: data.get("amount"),
        effectiveAt: new Date(data.get("effectiveAt")).toISOString(),
        source: data.get("source")
    }), () => location.reload());
    submit(document.querySelector("#ingredient-remove"), "DELETE", path, null,
        () => location.assign("/admin/ingredients"));
}
