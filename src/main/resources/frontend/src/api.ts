export type Nutrition = {
    kcal: string;
    protein: string;
    fat: string;
    carbs: string;
};
export type Reference = { id: string; name: string; code: string };
export type Profile = {
    id: string;
    name: string;
    heightCm: string | null;
    weightKg: string | null;
    onboardingCompleted: boolean;
    restrictionsRevision: number;
    allergenIds: string[];
    excludedIngredientIds: string[];
    preferenceTagIds: string[];
};
export type Dish = {
    id: string;
    versionId: string;
    name: string;
    description: string;
    difficulty: number;
    cookMinutes: number;
    yieldGrams: string;
    defaultPortionGrams: string;
    nutrition100g: Nutrition;
    cost100g: string | null;
    imagePath: string;
    imageAlt: string;
    mealTypes: string[];
    reaction: string | null;
    favorite: boolean;
    eligibility: { eligible: boolean; reasons: string[] };
    ingredients: {
        id: string;
        name: string;
        grams: string;
        price100g: string;
        priceDate: string;
        priceSource: string;
    }[];
    steps: string[];
    nutritionBasis: string;
};
export type Page<T> = {
    items: T[];
    nextCursor: string | null;
    emptyReason?: string;
};
export type Plan = {
    id: string;
    startDate: string;
    daysCount: number;
    state: string;
    revision: number;
};
export type Item = {
    id: string;
    dayIndex: number;
    mealType: string;
    dishId: string;
    versionId: string;
    name: string;
    imagePath: string;
    portionGrams: string;
    nutrition100g: Nutrition;
    nutrition: Nutrition;
    cost: string;
    repeated: boolean;
    conflicts: string[];
};
export type PlanView = {
    plan: Plan;
    items: Item[];
    dayTotals: Record<string, { nutrition: Nutrition; cost: string }>;
    totals: { nutrition: Nutrition; cost: string };
    warnings: string[];
    hasConflicts: boolean;
};
export type Shopping = {
    items: {
        ingredientId: string;
        name: string;
        grams: string;
        cost: string;
        priceDates: string[];
    }[];
    totalCost: string;
    hasConflicts: boolean;
};
export type Ready = {
    candidateCounts: Record<string, number>;
    missingMealTypes: string[];
    canGenerate: boolean;
};

export class ApiError extends Error {
    constructor(
        public code: string,
        message: string,
        public details: Record<string, unknown> = {},
        public status = 0,
        public traceId = "",
        public fieldErrors: Record<string, string> = {},
    ) {
        super(message);
    }
}

let csrf: string | null = null;

export async function refreshCsrf() {
    const r = await fetch("/api/v1/auth/csrf", {credentials: "same-origin"});
    if (!r.ok) throw new Error("Не удалось подключиться к серверу");
    const b = await r.json();
    csrf = b.csrfToken;
}

export async function api<T>(
    path: string,
    method = "GET",
    body?: unknown,
    headers: Record<string, string> = {},
): Promise<T> {
    if (method !== "GET" && !csrf) await refreshCsrf();
    const response = await fetch("/api/v1" + path, {
        method,
        credentials: "same-origin",
        signal: AbortSignal.timeout(20000),
        headers: {
            "Content-Type": "application/json",
            ...(method !== "GET" ? {"X-CSRF-TOKEN": csrf!} : {}),
            ...headers,
        },
        body: body === undefined ? undefined : JSON.stringify(body),
    });
    if (!response.ok) {
        const e = await response.json().catch(() => ({
            code: "NETWORK_ERROR",
            message: "Не удалось выполнить запрос",
        }));
        if (e.code === "CSRF_INVALID") {
            csrf = null;
        }
        throw new ApiError(
            e.code,
            e.message,
            e.details,
            response.status,
            e.traceId,
            e.fieldErrors,
        );
    }
    return response.status === 204 ? (undefined as T) : response.json();
}

export const meals: Record<string, string> = {
    BREAKFAST: "Завтрак",
    LUNCH: "Обед",
    SNACK: "Перекус",
    DINNER: "Ужин",
};
export const reasons: Record<string, string> = {
    ALLERGEN: "Содержит указанный аллерген или его следы",
    EXCLUDED_INGREDIENT: "Есть исключённый продукт",
    INACTIVE_DISH: "Блюдо больше не доступно",
    UNPUBLISHED: "Рецепт снят с публикации",
    INACTIVE_INGREDIENT: "Ингредиент недоступен",
    UNREVIEWED_ALLERGENS: "Состав требует проверки",
    MISSING_PRICE: "Нет справочной цены",
    EMPTY_COMPOSITION: "Не указан состав",
};
export const money = (v: string | number | null) =>
    v == null
        ? "Нет цены"
        : new Intl.NumberFormat("ru-RU", {
            style: "currency",
            currency: "RUB",
            maximumFractionDigits: 2,
        }).format(Number(v));
export const number = (v: string | number, d = 0) =>
    new Intl.NumberFormat("ru-RU", {maximumFractionDigits: d}).format(
        Number(v),
    );
