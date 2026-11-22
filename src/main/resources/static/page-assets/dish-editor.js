const form = document.querySelector("#dish-editor");
const fields = document.querySelector("#recipe-fields");
const statusLine = document.querySelector("#editor-status");
const ingredients = document.querySelector("#recipe-ingredients");
const steps = document.querySelector("#recipe-steps");

function addRow(type, initial = {}) {
    const list = type === "ingredient" ? ingredients : steps;
    if (list.children.length >= 100) return;
    const row = document.querySelector(`#${type}-row`).content.firstElementChild.cloneNode(true);
    if (type === "ingredient") {
        const select = row.querySelector("select");
        if (initial.ingredient && !Array.from(select.options).some(option => option.value === initial.ingredient)) {
            select.add(new Option("Недоступный ингредиент", initial.ingredient, false, false));
        }
        select.value = initial.ingredient ?? "";
        row.querySelector("[name=grams]").value = initial.grams ?? "";
    } else {
        row.querySelector("textarea").value = initial.step ?? "";
    }
    row.querySelector("[data-remove]").addEventListener("click", () => row.remove());
    list.append(row);
}

for (const [list, type] of [[ingredients, "ingredient"], [steps, "step"]]) {
    const existing = Array.from(list.children, row => ({...row.dataset}));
    list.replaceChildren();
    for (const values of existing.length ? existing : [{}]) addRow(type, values);
    document.querySelector(`[data-add=${type}]`).addEventListener("click", () => addRow(type));
}

form.addEventListener("submit", async event => {
    event.preventDefault();
    const data = new FormData(form);
    const {dishId, versionId, lockVersion} = form.dataset;
    const recipe = {};
    for (const key of ["name", "description", "nutritionBasis", "imagePath", "imageAlt", "imageSource", "imageLicense"])
        recipe[key] = data.get(key);
    for (const key of ["difficulty", "cookMinutes", "yieldGrams", "portionGrams", "kcal", "protein", "fat", "carbs"])
        recipe[key] = Number(data.get(key));
    recipe.primaryFeedType = data.get("primaryFeedType");
    recipe.mealTypes = data.getAll("mealTypes");
    recipe.tagIds = data.getAll("tagIds");
    if (data.get("catalogGroup")) recipe.tagIds.push(data.get("catalogGroup"));
    recipe.steps = data.getAll("step");
    const amounts = data.getAll("grams");
    recipe.ingredients = data.getAll("ingredientId").map((ingredientId, index) => ({
        ingredientId, grams: Number(amounts[index])
    }));
    if (!recipe.ingredients.length || !recipe.steps.length || !recipe.mealTypes.includes(recipe.primaryFeedType)) {
        statusLine.textContent = "Добавьте ингредиент и шаг. Отметьте основную категорию в списке категорий.";
        return;
    }
    const base = "/api/v1/admin/dishes";
    const versions = `${base}/${dishId}/versions`;
    const url = versionId ? `${versions}/${versionId}?lockVersion=${lockVersion}` : dishId ? versions : base;
    fields.disabled = true;
    statusLine.textContent = "Сохраняем черновик…";
    try {
        const response = await fetch(url, {
            method: versionId ? "PUT" : "POST",
            headers: {"Content-Type": "application/json", "X-CSRF-TOKEN": data.get("_csrf")},
            body: JSON.stringify(dishId ? recipe : {code: data.get("code"), recipe})
        });
        const result = await response.json();
        if (!response.ok) {
            const fieldErrors = Object.entries(result.fieldErrors ?? {})
                .map(([field, message]) => `${field}: ${message}`).join(". ");
            throw new Error(fieldErrors || result.message || `Не удалось сохранить (HTTP ${response.status}).`);
        }
        location.assign(`/admin/dishes/${dishId || result.dishId}`);
    } catch (error) {
        statusLine.textContent = error.message;
        fields.disabled = false;
    }
});
