import React, {useEffect, useRef, useState} from "react";
import {createRoot} from "react-dom/client";
import {
    api,
    ApiError,
    Dish,
    Item,
    meals,
    money,
    number,
    Nutrition,
    Page,
    Plan,
    PlanView,
    Profile,
    Ready,
    reasons,
    Reference,
    refreshCsrf,
    Shopping,
} from "./api";
import "./style.css";

const icon = (name: string) =>
    ({discover: "◈", plans: "▦", favorites: "♡", history: "↺", profile: "○"})[
        name
        ] || "•";
const titles: Record<string, string> = {
    discover: "Выбрать блюда",
    plans: "Мои рационы",
    favorites: "Избранное",
    history: "История",
    profile: "Профиль",
};
type Refs = {
    allergens: Reference[];
    tags: Reference[];
    mealTypes: Reference[];
    demoMode: boolean;
    catalogSize: number;
};
type Run = (fn: () => Promise<void>) => Promise<void>;

function Difficulty({value}: { value: number }) {
    return (
        <span className="difficulty">
      {value === 0 ? (
          "Без готовки"
      ) : (
          <>
              Сложность {value} / 5{" "}
              <span aria-hidden="true">
            {"★".repeat(value)}
                  {"☆".repeat(5 - value)}
          </span>
          </>
      )}
    </span>
    );
}

function SourceText({text}: { text: string }) {
    return (
        <>
            {text.split(/(https?:\/\/[^\s<>]+)/g).map((part, index) => {
                if (!/^https?:\/\//.test(part)) return part;
                const url = part.replace(/[.,;)]*$/, "");
                try {
                    const host = new URL(url).hostname;
                    return (
                        <React.Fragment key={index}>
                            <a
                                href={url}
                                target="_blank"
                                rel="noopener noreferrer"
                                title={url}
                            >
                                Источник: {host} ↗
                            </a>
                            {part.slice(url.length)}
                        </React.Fragment>
                    );
                } catch {
                    return part;
                }
            })}
        </>
    );
}

function useRoute() {
    const [route, set] = useState(location.hash.slice(1) || "discover");
    useEffect(() => {
        const change = () => set(location.hash.slice(1) || "discover");
        addEventListener("hashchange", change);
        return () => removeEventListener("hashchange", change);
    }, []);
    return route;
}

const go = (route: string) => {
    location.hash = route;
};

function Macro({
                   value,
                   caption = "На порцию",
               }: {
    value: Nutrition;
    caption?: string;
}) {
    return (
        <div className="macros" aria-label={caption}>
            <div>
                <strong>{number(value.kcal)}</strong>
                <small>ккал</small>
            </div>
            <div>
                <strong>{number(value.protein, 1)}</strong>
                <small>белки, г</small>
            </div>
            <div>
                <strong>{number(value.fat, 1)}</strong>
                <small>жиры, г</small>
            </div>
            <div>
                <strong>{number(value.carbs, 1)}</strong>
                <small>углеводы, г</small>
            </div>
        </div>
    );
}

function Empty({
                   title,
                   children,
               }: {
    title: string;
    children?: React.ReactNode;
}) {
    return (
        <div className="empty">
            <span>◌</span>
            <h2>{title}</h2>
            {children}
        </div>
    );
}

function FoodImage({
                       dish,
                       caption = true,
                   }: {
    dish: { imagePath: string; name?: string; imageAlt?: string };
    caption?: boolean;
}) {
    const [failedImage, setFailedImage] = useState<string | null>(null);
    const failed = failedImage === dish.imagePath;
    const photo = /\.(jpg|jpeg|png|webp)$/i.test(dish.imagePath);
    return (
        <>
            <img
                draggable={false}
                src={failed ? "/images/lunch.svg" : dish.imagePath}
                alt={failed ? "Резервная иллюстрация: " + (dish.name || "блюдо") : dish.imageAlt || (photo ? "Фото похожего блюда: " + dish.name : dish.name) || "Иллюстрация блюда"}
                onError={() => {
                    if (!failed) setFailedImage(dish.imagePath);
                }}
            />
            {photo && !failed && caption && <span className="photo-caption">Фото похожего блюда</span>}
        </>
    );
}

function App() {
    const [profile, setProfile] = useState<Profile | null>(null),
        [refs, setRefs] = useState<Refs | null>(null),
        [loading, setLoading] = useState(true),
        [working, setBusy] = useState(false),
        [retryAt, setRetryAt] = useState(0),
        [error, setError] = useState("");
    const route = useRoute();
    const [details, setDetails] = useState<Dish | null>(null);
    const dialog = useRef<HTMLDialogElement>(null);
    const busy = working || retryAt > Date.now();
    useEffect(() => {
        if (retryAt > Date.now()) {
            const timer = setTimeout(() => setRetryAt(0), retryAt - Date.now() + 20);
            return () => clearTimeout(timer);
        }
    }, [retryAt]);
    const report = (e: unknown) => {
        if (e instanceof ApiError && e.code === "AUTH_REQUIRED") setProfile(null);
        if (e instanceof ApiError && e.code === "RATE_LIMITED")
            setRetryAt(Date.now() + Number(e.details.retryAfterSeconds || 60) * 1000);
        setError(
            e instanceof ApiError && Object.keys(e.fieldErrors || {}).length
                ? Object.values(e.fieldErrors).join(". ")
                : e instanceof ApiError && e.code === "INSUFFICIENT_CANDIDATES"
                    ? e.message +
                    ": " +
                    ((e.details.missingMealTypes || []) as string[])
                        .map((m) => meals[m])
                        .join(", ")
                    : e instanceof ApiError && e.status >= 500
                        ? e.message + " · Код обращения: " + e.traceId
                        : e instanceof Error
                            ? e instanceof TypeError
                                ? "Нет соединения с сервером. Проверьте сеть и повторите действие."
                                : e.name === "TimeoutError"
                                    ? "Сервер отвечает слишком долго. Повторите действие; ваши изменения не потеряются."
                                    : e.message
                            : "Не удалось подключиться к серверу. Попробуйте снова.",
        );
    };
    const run: Run = async (fn) => {
        setError("");
        setBusy(true);
        try {
            await fn();
        } catch (e) {
            report(e);
        } finally {
            setBusy(false);
        }
    };
    const boot = async () => {
        const p = await api<Profile>("/me");
        const r = await api<Refs>("/reference-data");
        setProfile(p);
        setRefs(r);
    };
    useEffect(() => {
        boot()
            .catch((e) => {
                if (!(e instanceof ApiError && e.status === 401)) report(e);
            })
            .finally(() => setLoading(false));
    }, []);
    useEffect(() => {
        if (details) dialog.current?.showModal();
        else dialog.current?.close();
    }, [details]);
    const openDish = (id: string, planId?: string, itemId?: string) =>
        run(async () =>
            setDetails(
                await api<Dish>(
                    planId && itemId
                        ? `/meal-plans/${planId}/items/${itemId}/recipe`
                        : "/dishes/" + id,
                ),
            ),
        );
    if (loading)
        return (
            <div className="boot" role="status">
                <div className="brand">◒ По вкусу</div>
                <p>Открываем вашу кухню…</p>
            </div>
        );
    return (
        <>
            {profile ? (
                <div className="layout">
                    <aside className="sidebar">
                        <a className="brand" href="#discover">
                            ◒{" "}
                            <span>
                По вкусу<small>питание в своём ритме</small>
              </span>
                        </a>
                        <nav aria-label="Основная навигация">
                            {Object.entries(titles).map(([key, title]) => (
                                <a
                                    key={key}
                                    className={
                                        route.startsWith(key) ||
                                        (key === "plans" && route.startsWith("plan/"))
                                            ? "active"
                                            : ""
                                    }
                                    href={"#" + key}
                                >
                                    <span aria-hidden="true">{icon(key)}</span>
                                    {title}
                                </a>
                            ))}
                        </nav>
                        <div className="sidebar-bottom">
                            <p>
                                Меньше «что приготовить?»
                                <br/>
                                Больше любимой еды.
                            </p>
                            <button
                                className="text-button"
                                disabled={busy}
                                onClick={() =>
                                    run(async () => {
                                        await api("/auth/logout", "POST");
                                        await refreshCsrf();
                                        setProfile(null);
                                        setRefs(null);
                                    })
                                }
                            >
                                Выйти из аккаунта ↗
                            </button>
                        </div>
                    </aside>
                    <main>
                        <header className="topbar">
                            <span>ВАША МАЛЕНЬКАЯ КУХНЯ</span>
                            <button
                                className="text-button mobile-logout"
                                disabled={busy}
                                onClick={() =>
                                    run(async () => {
                                        await api("/auth/logout", "POST");
                                        await refreshCsrf();
                                        setProfile(null);
                                        setRefs(null);
                                    })
                                }
                            >
                                Выйти из аккаунта
                            </button>
                            <button
                                className="avatar"
                                onClick={() => go("profile")}
                                aria-label="Открыть профиль"
                            >
                                {profile.name?.slice(0, 1) || "Я"}
                            </button>
                        </header>
                        {error && (
                            <div className="notice error" role="alert">
                                {error}
                                <button
                                    aria-label="Закрыть сообщение"
                                    onClick={() => setError("")}
                                >
                                    ×
                                </button>
                            </div>
                        )}
                        {refs?.demoMode && (
                            <div className="demo">
                                Предварительный каталог · {refs.catalogSize} блюд. КБЖУ
                                расчётные, цены ориентировочные. Состав и следы аллергенов
                                конкретных продуктов нужно проверять.
                            </div>
                        )}
                        {!profile.onboardingCompleted ? (
                            <ProfileForm
                                profile={profile}
                                refs={refs}
                                saved={setProfile}
                                run={run}
                                busy={busy}
                            />
                        ) : route === "profile" ? (
                            <ProfileForm
                                profile={profile}
                                refs={refs}
                                saved={setProfile}
                                run={run}
                                busy={busy}
                            />
                        ) : route.startsWith("plan/") ? (
                            <PlanScreen
                                id={route.split("/")[1]}
                                shoppingMode={route.endsWith("/shopping")}
                                run={run}
                                busy={busy}
                                openDish={openDish}
                            />
                        ) : route === "plans" ? (
                            <Plans run={run} busy={busy}/>
                        ) : (
                            <Discovery
                                key={route}
                                mode={
                                    route === "favorites"
                                        ? "favorites"
                                        : route === "history"
                                            ? "history"
                                            : "feed"
                                }
                                run={run}
                                busy={busy}
                                openDish={openDish}
                            />
                        )}
                        <footer>
                            По вкусу <span>Простые решения на каждый день</span>
                        </footer>
                    </main>
                </div>
            ) : (
                <Auth busy={busy} run={run} onLogin={boot} error={error}/>
            )}
            <dialog
                ref={dialog}
                onCancel={() => setDetails(null)}
                onClick={(e) => {
                    if (e.target === dialog.current) setDetails(null);
                }}
            >
                {details && (
                    <>
                        <button
                            className="close-dialog"
                            aria-label="Закрыть рецепт"
                            onClick={() => setDetails(null)}
                        >
                            ×
                        </button>
                        <div className="detail-image">
                            <FoodImage dish={details}/>
                        </div>
                        <div className="dialog-body">
                            <div className="eyebrow">РЕЦЕПТ · {details.cookMinutes} МИН</div>
                            <h2>{details.name}</h2>
                            <p className="muted">
                                <Difficulty value={details.difficulty}/>
                            </p>
                            <p>{details.description}</p>
                            {!details.eligibility.eligible && (
                                <div className="notice error">
                                    {details.eligibility.reasons
                                        .map((r) => reasons[r] || r)
                                        .join(". ")}
                                </div>
                            )}
                            <h3>На 100 г готового блюда · {money(details.cost100g)}</h3>
                            <Macro value={details.nutrition100g}/>
                            <p>
                                Выход: {number(details.yieldGrams, 1)} г · Стандартная порция:{" "}
                                {number(details.defaultPortionGrams, 1)} г
                            </p>
                            <h3>Ингредиенты на весь рецепт</h3>
                            <ul className="ingredients">
                                {details.ingredients.map((i) => (
                                    <li key={i.id}>
                    <span>
                      {i.name}
                        <small>
                        {i.priceDate
                            ? new Date(i.priceDate).toLocaleDateString("ru-RU")
                            : ""}{" "}
                            · {money(i.price100g)} / 100 г
                      </small>
                      <details className="source-details">
                        <summary>Источник цены</summary>
                        <small>
                          <SourceText
                              text={i.priceSource || "Источник не указан"}
                          />
                        </small>
                      </details>
                    </span>
                                        <strong>{number(i.grams, 1)} г</strong>
                                    </li>
                                ))}
                            </ul>
                            <h3>Как приготовить</h3>
                            <ol className="steps">
                                {details.steps.map((step, i) => (
                                    <li key={i}>{step}</li>
                                ))}
                            </ol>
                            <details className="source-details">
                                <summary>Источники и основание расчёта</summary>
                                <p className="muted">
                                    <SourceText
                                        text={details.nutritionBasis.split("\n[import:")[0]}
                                    />
                                </p>
                            </details>
                        </div>
                    </>
                )}
            </dialog>
            {working && (
                <div
                    className="busy-line"
                    role="status"
                    aria-label="Сохраняем изменения"
                />
            )}
        </>
    );
}

function Auth({
                  busy,
                  run,
                  onLogin,
                  error,
              }: {
    busy: boolean;
    run: Run;
    onLogin: () => Promise<void>;
    error: string;
}) {
    const [register, setRegister] = useState(false),
        [show, setShow] = useState(false),
        [success, setSuccess] = useState("");
    return (
        <div className="auth">
            <section className="auth-story">
                <div className="brand">◒ По вкусу</div>
                <div>
                    <span className="eyebrow">ЕДА, КОТОРАЯ ВАМ ПОДХОДИТ</span>
                    <h1>
                        Вкусная неделя
                        <br/>
                        начинается
                        <br/>с вашего <em>«да».</em>
                    </h1>
                    <p>
                        Выбирайте любимые блюда.
                        <br/>
                        Мы соберём меню и список покупок.
                    </p>
                    <div className="auth-tags">
                        <span>Ваши предпочтения</span>
                        <span>Понятный состав</span>
                        <span>Меню на 7 дней</span>
                    </div>
                </div>
                <small>Больше времени на то, что вы любите.</small>
            </section>
            <section className="auth-form">
                <div className="eyebrow">ДОБРО ПОЖАЛОВАТЬ НА КУХНЮ</div>
                <h2>{register ? "Начнём знакомство" : "С возвращением"}</h2>
                <p className="muted">
                    {register
                        ? "Создайте аккаунт, чтобы сохранить свой выбор."
                        : "Ваши блюда и планы уже ждут вас."}
                </p>
                <div className="segmented">
                    <button
                        className={!register ? "selected" : ""}
                        onClick={() => {
                            setRegister(false);
                            setSuccess("");
                        }}
                    >
                        Войти
                    </button>
                    <button
                        className={register ? "selected" : ""}
                        onClick={() => {
                            setRegister(true);
                            setSuccess("");
                        }}
                    >
                        Создать аккаунт
                    </button>
                </div>
                {error && (
                    <div className="notice error" role="alert">
                        {error}
                    </div>
                )}
                {success && (
                    <div className="notice" role="status">
                        {success}
                    </div>
                )}
                <form
                    onSubmit={(e) => {
                        e.preventDefault();
                        const data = new FormData(e.currentTarget);
                        run(async () => {
                            const body = {
                                login: data.get("login"),
                                password: data.get("password"),
                            };
                            if (register) {
                                await api("/auth/register", "POST", body);
                                setRegister(false);
                                setSuccess(
                                    "Аккаунт создан. Теперь войдите с тем же логином и паролем.",
                                );
                            } else {
                                await api("/auth/login", "POST", body);
                                await refreshCsrf();
                                await onLogin();
                                go("discover");
                            }
                        });
                    }}
                >
                    <label>
                        Логин
                        <input
                            name="login"
                            autoComplete="username"
                            required
                            pattern="[a-zA-Z0-9_]{3,32}"
                            minLength={3}
                            maxLength={32}
                            placeholder="Например, alex_kitchen"
                        />
                        <small>Латинские буквы, цифры и _ · от 3 до 32 символов</small>
                    </label>
                    <label>
                        Пароль
                        <div className="password">
                            <input
                                name="password"
                                type={show ? "text" : "password"}
                                aria-label="Пароль"
                                autoComplete={register ? "new-password" : "current-password"}
                                required
                                minLength={12}
                                maxLength={128}
                                placeholder="Не менее 12 символов"
                            />
                            <button
                                type="button"
                                aria-label={show ? "Скрыть пароль" : "Показать пароль"}
                                onClick={() => setShow(!show)}
                            >
                                {show ? "Скрыть" : "Показать"}
                            </button>
                        </div>
                    </label>
                    <button className="primary wide" disabled={busy}>
                        {busy
                            ? "Подождите…"
                            : register
                                ? "Создать аккаунт →"
                                : "Войти на кухню →"}
                    </button>
                </form>
                <p className="fine-print">
                    Сервис помогает планировать питание и расходы.
                    <br/>
                    Он не назначает медицинские диеты.
                </p>
            </section>
        </div>
    );
}

function ProfileForm({
                         profile,
                         refs,
                         saved,
                         run,
                         busy,
                     }: {
    profile: Profile;
    refs: Refs | null;
    saved: (p: Profile) => void;
    run: Run;
    busy: boolean;
}) {
    const [allergens, setAllergens] = useState(profile.allergenIds),
        [excluded, setExcluded] = useState(profile.excludedIngredientIds),
        [preferences, setPreferences] = useState(profile.preferenceTagIds);
    const [query, setQuery] = useState(""),
        [products, setProducts] = useState<Reference[]>([]),
        [message, setMessage] = useState("");
    useEffect(() => {
        let live = true;
        const timer = setTimeout(() => {
            api<Page<Reference>>(
                "/ingredients?q=" + encodeURIComponent(query) + "&limit=50",
            )
                .then((p) => {
                    if (live) setProducts(p.items);
                })
                .catch(() => {
                });
        }, 200);
        return () => {
            live = false;
            clearTimeout(timer);
        };
    }, [query]);
    const toggle = (list: string[], id: string) =>
        list.includes(id) ? list.filter((x) => x !== id) : [...list, id];
    return (
        <section className="page">
            <div className="eyebrow">
                {profile.onboardingCompleted ? "ВАШИ НАСТРОЙКИ" : "ШАГ 1 · ЗНАКОМИМСЯ"}
            </div>
            <h1>
                {profile.onboardingCompleted
                    ? "По вашим правилам"
                    : "Давайте подберём ваш вкус"}
            </h1>
            <p className="lead">
                Расскажите о себе и отметьте ограничения. Их можно изменить в любой
                момент.
            </p>
            <form
                className="profile-form"
                onSubmit={(e) => {
                    e.preventDefault();
                    const data = new FormData(e.currentTarget);
                    run(async () => {
                        await api("/me/profile", "PUT", {
                            name: data.get("name"),
                            heightCm: data.get("height") || null,
                            weightKg: data.get("weight") || null,
                        });
                        const updated = await api<Profile & {
                            affectedSavedPlans: number
                        }>("/me/food-settings", "PUT", {
                            allergenIds: allergens,
                            excludedIngredientIds: excluded,
                            preferenceTagIds: preferences,
                            onboardingCompleted: true,
                        });
                        saved(updated);
                        setMessage(
                            updated.affectedSavedPlans > 0
                                ? `Настройки сохранены. Затронуто сохранённых меню: ${updated.affectedSavedPlans}. Проверьте отмеченные ограничения в меню.`
                                : "Настройки сохранены.",
                        );
                        if (!profile.onboardingCompleted) go("discover");
                    });
                }}
            >
                <div className="panel">
                    <h2>Как к вам обращаться?</h2>
                    <div className="form-grid">
                        <label>
                            Имя
                            <input
                                name="name"
                                defaultValue={profile.name}
                                required
                                maxLength={80}
                                placeholder="Ваше имя"
                            />
                        </label>
                        <label>
                            Рост, см <small>необязательно</small>
                            <input
                                name="height"
                                type="number"
                                min="50"
                                max="260"
                                step="0.1"
                                defaultValue={profile.heightCm || ""}
                            />
                        </label>
                        <label>
                            Вес, кг <small>необязательно</small>
                            <input
                                name="weight"
                                type="number"
                                min="10"
                                max="500"
                                step="0.01"
                                defaultValue={profile.weightKg || ""}
                            />
                        </label>
                    </div>
                </div>
                <div className="panel">
                    <span className="section-number">01 / БЕЗОПАСНОСТЬ СОСТАВА</span>
                    <h2>Пищевые аллергии</h2>
                    <p className="muted">
                        Исключаем и продукты, и возможные следы указанных аллергенов. Состав
                        всегда проверяйте самостоятельно.
                    </p>
                    <div className="checks">
                        {refs?.allergens.map((a) => (
                            <label
                                key={a.id}
                                className={allergens.includes(a.id) ? "checked" : ""}
                            >
                                <input
                                    type="checkbox"
                                    checked={allergens.includes(a.id)}
                                    onChange={() => setAllergens(toggle(allergens, a.id))}
                                />
                                {a.name}
                            </label>
                        ))}
                    </div>
                    <p className="muted">
                        {allergens.length
                            ? "Выбрано аллергенов: " + allergens.length
                            : "Аллергий не указано — этот выбор подтвердится при сохранении."}
                    </p>
                </div>
                <div className="panel">
                    <span className="section-number">02 / ЛИЧНЫЕ ПРЕДПОЧТЕНИЯ</span>
                    <h2>Какие продукты исключить?</h2>
                    <p className="muted">Эти ингредиенты не попадут в новые подборы.</p>
                    <label>
                        Найти продукт
                        <input
                            value={query}
                            onChange={(e) => setQuery(e.target.value)}
                            placeholder="Например, молоко"
                        />
                    </label>
                    <div className="checks ingredient-checks">
                        {products.map((p) => (
                            <label
                                key={p.id}
                                className={excluded.includes(p.id) ? "checked" : ""}
                            >
                                <input
                                    type="checkbox"
                                    checked={excluded.includes(p.id)}
                                    onChange={() => setExcluded(toggle(excluded, p.id))}
                                />
                                {p.name}
                            </label>
                        ))}
                    </div>
                    {excluded.length > 0 && (
                        <button
                            type="button"
                            className="text-button"
                            onClick={() => setExcluded([])}
                        >
                            Снять все исключения ({excluded.length})
                        </button>
                    )}
                    {!!refs?.tags.length && (
                        <>
                            <h3>Любимые направления</h3>
                            <div className="checks">
                                {refs.tags.map((t) => (
                                    <label key={t.id}>
                                        <input
                                            type="checkbox"
                                            checked={preferences.includes(t.id)}
                                            onChange={() => setPreferences(toggle(preferences, t.id))}
                                        />
                                        {t.name}
                                    </label>
                                ))}
                            </div>
                        </>
                    )}
                </div>
                {message && (
                    <div className="notice" role="status">
                        {message}
                    </div>
                )}
                <div className="form-actions">
                    <p>
                        Изменение ограничений может отметить
                        <br/>
                        конфликтующие блюда в сохранённых меню.
                    </p>
                    <button className="primary" disabled={busy}>
                        {profile.onboardingCompleted
                            ? "Сохранить настройки"
                            : "Подтвердить и выбрать блюда →"}
                    </button>
                </div>
            </form>
            {profile.onboardingCompleted && (
                <details className="danger-zone">
                    <summary>Удалить аккаунт и личные данные</summary>
                    <p>
                        Профиль, лайки и рационы будут удалены без возможности
                        восстановления.
                    </p>
                    <form
                        onSubmit={(e) => {
                            e.preventDefault();
                            const pass = new FormData(e.currentTarget).get("password");
                            if (confirm("Удалить аккаунт и все личные данные?"))
                                run(async () => {
                                    await api("/me", "DELETE", {currentPassword: pass});
                                    location.reload();
                                });
                        }}
                    >
                        <label>
                            Текущий пароль
                            <input
                                name="password"
                                type="password"
                                autoComplete="current-password"
                                required
                                minLength={12}
                            />
                        </label>
                        <button className="danger" disabled={busy}>
                            Удалить аккаунт
                        </button>
                    </form>
                </details>
            )}
        </section>
    );
}

function Discovery({
                       mode,
                       run,
                       busy,
                       openDish,
                   }: {
    mode: "feed" | "favorites" | "history";
    run: Run;
    busy: boolean;
    openDish: (id: string, planId?: string, itemId?: string) => Promise<void>;
}) {
    const [page, setPage] = useState<Page<Dish> | null>(null),
        [ready, setReady] = useState<Ready | null>(null),
        [filter, setFilter] = useState(""),
        [loading, setLoading] = useState(true);
    const pointer = useRef<{ x: number; y: number; id: number } | null>(null);
    const suppressSwipeClick = useRef(false);
    const path =
        mode === "feed"
            ? "/dishes/feed"
            : mode === "favorites"
                ? "/favorites"
                : "/me/reactions";
    const load = async () => {
        setLoading(true);
        try {
            setPage(
                await api<Page<Dish>>(path + (filter ? "?reaction=" + filter : "")),
            );
            setReady(await api<Ready>("/meal-plans/eligibility"));
        } finally {
            setLoading(false);
        }
    };
    useEffect(() => {
        run(load);
    }, [mode, filter]);
    const decide = (dish: Dish, reaction: string | null, favorite = false) =>
        run(async () => {
            await api(
                favorite ? "/favorites/" + dish.id : "/dishes/" + dish.id + "/reaction",
                reaction === null ? "DELETE" : "PUT",
                favorite || reaction === null ? undefined : {reaction},
            );
            await load();
        });
    const title =
        mode === "feed"
            ? "Что вам по вкусу?"
            : mode === "favorites"
                ? "Самое любимое"
                : "Ваш выбор — всегда под рукой";
    const current = page?.items[0];
    return (
        <section className="page">
            <div className="page-heading">
                <div>
                    <div className="eyebrow">
                        {mode === "feed" ? "ШАГ 2 · ВЫБИРАЕМ БЛЮДА" : "ЛИЧНАЯ КОЛЛЕКЦИЯ"}
                    </div>
                    <h1>{title}</h1>
                    <p className="lead">
                        {mode === "feed"
                            ? "Нравится блюдо? Сохраняйте. Из вашего выбора получится меню."
                            : mode === "favorites"
                                ? "Блюда, к которым хочется возвращаться."
                                : "Решение можно изменить. Ваши меню при этом сохранятся."}
                    </p>
                </div>
                {mode === "feed" && (
                    <span className="round-label">
            Ваш вкус.
            <br/>
            Ваш ритм.
          </span>
                )}
            </div>
            {ready && mode === "feed" && (
                <div className="readiness">
                    <div>
                        <span className="eyebrow">ОСНОВА ВАШЕГО МЕНЮ</span>
                        <div className="meal-counts">
                            {Object.entries(meals).map(([key, name]) => (
                                <span
                                    key={key}
                                    className={ready.candidateCounts[key] ? "complete" : ""}
                                >
                  {ready.candidateCounts[key] ? "✓" : "○"} {name}{" "}
                                    <b>{ready.candidateCounts[key]}</b>
                </span>
                            ))}
                        </div>
                    </div>
                    <button
                        className="primary"
                        disabled={!ready.canGenerate}
                        onClick={() => go("plans")}
                    >
                        Собрать рацион →
                    </button>
                </div>
            )}
            {mode === "history" && (
                <div className="tabs">
                    {[
                        ["", "Все решения"],
                        ["LIKE", "Понравились"],
                        ["SKIP", "Пропущены"],
                    ].map(([value, text]) => (
                        <button
                            key={value}
                            className={filter === value ? "selected" : ""}
                            onClick={() => setFilter(value)}
                        >
                            {text}
                        </button>
                    ))}
                </div>
            )}
            {loading ? (
                <p role="status">Открываем блюда…</p>
            ) : !page ? (
                <Empty title="Не удалось загрузить блюда">
                    <p>Проверьте соединение и повторите запрос.</p>
                    <button className="primary" disabled={busy} onClick={() => run(load)}>
                        Повторить загрузку
                    </button>
                </Empty>
            ) : mode === "feed" ? (
                current ? (
                    <div className="discovery-grid">
                        <article
                            className="swipe-card"
                            onPointerDown={(e) => {
                                suppressSwipeClick.current = false;
                                if (busy || !e.isPrimary || e.button !== 0 || (e.target as HTMLElement).closest("[data-no-swipe]")) {
                                    pointer.current = null;
                                    return;
                                }
                                pointer.current = {x: e.clientX, y: e.clientY, id: e.pointerId};
                                // Capture on the original button so a tap still opens its recipe.
                                const target = (e.target as HTMLElement).closest("button") || e.currentTarget;
                                target.setPointerCapture(e.pointerId);
                            }}
                            onPointerUp={(e) => {
                                const start = pointer.current;
                                pointer.current = null;
                                if (start && start.id === e.pointerId && !busy) {
                                    const delta = e.clientX - start.x;
                                    const vertical = e.clientY - start.y;
                                    if (Math.abs(delta) > 12 || Math.abs(vertical) > 12) {
                                        suppressSwipeClick.current = true;
                                        e.preventDefault();
                                        if (Math.abs(delta) > 90 && Math.abs(delta) > Math.abs(vertical) * 1.25)
                                            decide(current, delta > 0 ? "LIKE" : "SKIP");
                                        window.setTimeout(() => {
                                            suppressSwipeClick.current = false;
                                        }, 0);
                                    }
                                }
                            }}
                            onPointerCancel={() => {
                                pointer.current = null;
                            }}
                            onClickCapture={(e) => {
                                if (suppressSwipeClick.current) {
                                    suppressSwipeClick.current = false;
                                    e.preventDefault();
                                    e.stopPropagation();
                                }
                            }}
                        >
                            <button
                                className="card-photo"
                                onClick={() => openDish(current.id)}
                                aria-label={"Открыть рецепт " + current.name}
                            >
                                <FoodImage dish={current}/>
                                <span className="photo-label">
                  {current.mealTypes.map((m) => meals[m]).join(" · ")}
                </span>
                            </button>
                            <div className="card-copy">
                                <div className="meta">
                                    <span>{current.cookMinutes} мин</span>
                                    <Difficulty value={current.difficulty}/>
                                </div>
                                <button
                                    className="title-button"
                                    onClick={() => openDish(current.id)}
                                >
                                    <h2>{current.name} ↗</h2>
                                </button>
                                <div className="nutrition-label">
                                    НА 100 Г ГОТОВОГО БЛЮДА <b>{money(current.cost100g)}</b>
                                </div>
                                <Macro value={current.nutrition100g}/>
                            </div>
                            <div className="card-actions" data-no-swipe>
                                <button
                                    className="skip"
                                    disabled={busy}
                                    onClick={() => decide(current, "SKIP")}
                                    aria-label="Пропустить блюдо"
                                >
                                    × <small>Пропустить</small>
                                </button>
                                <button
                                    className="favorite"
                                    disabled={busy}
                                    onClick={() => decide(current, "LIKE", true)}
                                    aria-label="Добавить в избранное"
                                >
                                    ♡ <small>Избранное</small>
                                </button>
                                <button
                                    className="like"
                                    disabled={busy}
                                    onClick={() => decide(current, "LIKE")}
                                    aria-label="Нравится блюдо"
                                >
                                    ✓ <small>Нравится</small>
                                </button>
                            </div>
                        </article>
                        <aside className="discovery-note">
                            <span className="note-icon">✳</span>
                            <h2>
                                Хорошее меню <br/>
                                начинается <br/>с любимой еды.
                            </h2>
                            <p>
                                Выберите хотя бы одно блюдо для каждого приёма пищи. Смотреть
                                весь каталог не нужно.
                            </p>
                            <div className="note-rule"/>
                            <p>
                                Свайп вправо — нравится.
                                <br/>
                                Влево — пропустить.
                                <br/>
                                Кнопки делают то же самое.
                            </p>
                            <a href="#profile">Настроить ограничения ↗</a>
                        </aside>
                    </div>
                ) : (
                    <Empty
                        title={
                            page?.emptyReason === "NO_ELIGIBLE_DISHES"
                                ? "Под ваши ограничения пока нет блюд"
                                : "Вы посмотрели все подходящие блюда"
                        }
                    >
                        <p>Измените решения в истории или переходите к составлению меню.</p>
                        <a className="primary" href="#history">
                            Открыть историю →
                        </a>
                    </Empty>
                )
            ) : (
                <>
                    <div className="dish-grid">
                        {page?.items.map((d) => (
                            <article className="small-dish" key={d.id}>
                                <button className="small-photo" onClick={() => openDish(d.id)}>
                                    <FoodImage dish={d}/>
                                </button>
                                <div className="small-dish-body">
                  <span className="eyebrow">
                    {d.mealTypes.map((m) => meals[m]).join(" · ")}
                  </span>
                                    <button
                                        className="title-button"
                                        onClick={() => openDish(d.id)}
                                    >
                                        <h3>{d.name}</h3>
                                    </button>
                                    <p>
                                        {number(d.nutrition100g.kcal)} ккал · {money(d.cost100g)} /
                                        100 г
                                    </p>
                                    {!d.eligibility.eligible && (
                                        <p className="conflict">
                                            {d.eligibility.reasons
                                                .map((r) => reasons[r] || r)
                                                .join(". ")}
                                        </p>
                                    )}
                                    <div className="small-actions">
                                        {mode === "favorites" ? (
                                            <button
                                                disabled={busy}
                                                onClick={() =>
                                                    run(async () => {
                                                        await api("/favorites/" + d.id, "DELETE");
                                                        await load();
                                                    })
                                                }
                                            >
                                                Убрать из избранного
                                            </button>
                                        ) : (
                                            <>
                        <span>
                          {d.reaction === "LIKE" ? "✓ Нравится" : "× Пропущено"}
                        </span>
                                                <button disabled={busy} onClick={() => decide(d, null)}>
                                                    Снять решение
                                                </button>
                                            </>
                                        )}
                                    </div>
                                </div>
                            </article>
                        ))}
                    </div>
                    {!page?.items.length && (
                        <Empty title="Здесь пока пусто">
                            <p>Начните с выбора блюд — любимое всегда будет рядом.</p>
                            <a className="primary" href="#discover">
                                Выбрать блюда →
                            </a>
                        </Empty>
                    )}
                    {page?.nextCursor && (
                        <button
                            className="secondary"
                            disabled={busy}
                            onClick={() =>
                                run(async () => {
                                    const next = await api<Page<Dish>>(
                                        path +
                                        "?" +
                                        (filter ? "reaction=" + filter + "&" : "") +
                                        "cursor=" +
                                        encodeURIComponent(page.nextCursor!),
                                    );
                                    setPage({...next, items: [...page.items, ...next.items]});
                                })
                            }
                        >
                            Показать ещё
                        </button>
                    )}
                </>
            )}
        </section>
    );
}

function Plans({run, busy}: { run: Run; busy: boolean }) {
    const [plans, setPlans] = useState<Plan[]>([]),
        [cursor, setCursor] = useState<string | null>(null),
        [ready, setReady] = useState<Ready | null>(null);
    const today = () => {
        const parts = new Intl.DateTimeFormat("en-CA", {
            timeZone: "Asia/Yekaterinburg",
            year: "numeric",
            month: "2-digit",
            day: "2-digit",
        }).formatToParts(new Date());
        return ["year", "month", "day"]
            .map((k) => parts.find((p) => p.type === k)!.value)
            .join("-");
    };
    const [start, setStart] = useState(today),
        [days, setDays] = useState(7);
    useEffect(() => {
        run(async () => {
            const p = await api<Page<Plan>>("/meal-plans");
            setPlans(p.items);
            setCursor(p.nextCursor);
            setReady(await api<Ready>("/meal-plans/eligibility"));
        });
    }, []);
    const generate = () =>
        run(async () => {
            const request = JSON.stringify({startDate: start, daysCount: days});
            const cached = sessionStorage.getItem("generation");
            const previous = cached ? JSON.parse(cached) : null;
            const key =
                previous?.request === request ? previous.key : crypto.randomUUID();
            sessionStorage.setItem("generation", JSON.stringify({request, key}));
            const view = await api<PlanView>(
                "/meal-plans/generate",
                "POST",
                JSON.parse(request),
                {"Idempotency-Key": key},
            );
            sessionStorage.removeItem("generation");
            go("plan/" + view.plan.id);
        });
    return (
        <section className="page">
            <div className="eyebrow">ПЛАНИРУЕМ БЕЗ СУЕТЫ</div>
            <h1>Неделя, в которой всё по вкусу</h1>
            <p className="lead">
                Четыре приёма пищи в день. Только понравившиеся вам блюда.
            </p>
            <div className="generator panel">
                <div>
                    <span className="section-number">СОЗДАТЬ НОВЫЙ РАЦИОН</span>
                    <h2>Пусть меню сложится само</h2>
                    {ready && !ready.canGenerate && (
                        <p className="conflict">
                            Добавьте понравившиеся блюда:{" "}
                            {ready.missingMealTypes.map((m) => meals[m]).join(", ")}.{" "}
                            <a href="#discover">Выбрать →</a>
                        </p>
                    )}
                </div>
                <form
                    onSubmit={(e) => {
                        e.preventDefault();
                        generate();
                    }}
                >
                    <label>
                        Начало
                        <input
                            type="date"
                            required
                            min={today()}
                            value={start}
                            onChange={(e) => setStart(e.target.value)}
                        />
                    </label>
                    <label>
                        Дней
                        <select
                            value={days}
                            onChange={(e) => setDays(Number(e.target.value))}
                        >
                            {[1, 2, 3, 4, 5, 6, 7].map((n) => (
                                <option key={n} value={n}>
                                    {n}
                                </option>
                            ))}
                        </select>
                    </label>
                    <button className="primary" disabled={busy || !ready?.canGenerate}>
                        Собрать меню →
                    </button>
                </form>
            </div>
            <div className="section-heading">
                <h2>Сохранённые и черновики</h2>
                <span>{plans.length} рационов</span>
            </div>
            <div className="plans-grid">
                {plans.map((p) => (
                    <a className="plan-tile" key={p.id} href={"#plan/" + p.id}>
                        <div className="plan-symbol">▦</div>
                        <div>
              <span className="status-tag">
                {p.state === "SAVED" ? "Сохранён" : "Черновик"}
              </span>
                            <h3>
                                {new Date(p.startDate + "T12:00:00").toLocaleDateString(
                                    "ru-RU",
                                    {day: "numeric", month: "long", year: "numeric"},
                                )}
                            </h3>
                            <p>
                                {p.daysCount} дн. · {p.daysCount * 4} приёмов пищи
                            </p>
                        </div>
                        <span>↗</span>
                    </a>
                ))}
            </div>
            {!plans.length && (
                <Empty title="Первое меню — впереди">
                    <p>Выберите блюда и создайте свой первый рацион.</p>
                </Empty>
            )}
            {cursor && (
                <button
                    className="secondary"
                    disabled={busy}
                    onClick={() =>
                        run(async () => {
                            const p = await api<Page<Plan>>("/meal-plans?cursor=" + cursor);
                            setPlans([...plans, ...p.items]);
                            setCursor(p.nextCursor);
                        })
                    }
                >
                    Показать ещё
                </button>
            )}
        </section>
    );
}

function PlanScreen({
                        id,
                        shoppingMode,
                        run,
                        busy,
                        openDish,
                    }: {
    id: string;
    shoppingMode: boolean;
    run: Run;
    busy: boolean;
    openDish: (id: string, planId?: string, itemId?: string) => Promise<void>;
}) {
    const [view, setView] = useState<PlanView | null>(null),
        [shopping, setShopping] = useState<Shopping | null>(null),
        [day, setDay] = useState(1),
        [alternatives, setAlternatives] = useState<{
            item: Item;
            dishes: Dish[];
        } | null>(null);
    const [checked, setChecked] = useState<string[]>([]);
    const [loadError, setLoadError] = useState(false);
    const replaceDialog = useRef<HTMLDialogElement>(null);
    const reload = async () => {
        setLoadError(false);
        try {
            setView(await api<PlanView>("/meal-plans/" + id));
            if (shoppingMode)
                setShopping(
                    await api<Shopping>("/meal-plans/" + id + "/shopping-list"),
                );
        } catch (e) {
            setLoadError(true);
            throw e;
        }
    };
    useEffect(() => {
        setView(null);
        setAlternatives(null);
        setDay(1);
        run(reload);
    }, [id, shoppingMode]);
    useEffect(() => {
        if (alternatives) replaceDialog.current?.showModal();
        else replaceDialog.current?.close();
    }, [alternatives]);
    const mutate = (path: string, method: string, body: unknown) =>
        run(async () => {
            try {
                setView(await api<PlanView>("/meal-plans/" + id + path, method, body));
            } catch (e) {
                await reload();
                throw e;
            }
        });
    if (!view)
        return (
            <section className="page">
                {loadError ? (
                    <Empty title="Рацион не удалось открыть">
                        <p>Обновите данные или вернитесь к списку меню.</p>
                        <button
                            className="primary"
                            disabled={busy}
                            onClick={() => run(reload)}
                        >
                            Повторить загрузку
                        </button>
                    </Empty>
                ) : (
                    <p role="status">Открываем ваш рацион…</p>
                )}
                <a href="#plans">К моим рационам</a>
            </section>
        );
    const plan = view.plan;
    const totals = view.dayTotals[day];
    return (
        <section className="page">
            <a className="back" href="#plans">
                ← Мои рационы
            </a>
            <div className="page-heading">
                <div>
                    <div className="eyebrow">
                        {plan.state === "SAVED" ? "СОХРАНЁННЫЙ РАЦИОН" : "ВАШ ЧЕРНОВИК"} ·{" "}
                        {plan.daysCount} ДН.
                    </div>
                    <h1>
                        {shoppingMode ? "Всё для вашей недели" : "Меню без лишних вопросов"}
                    </h1>
                    <p className="lead">
                        С{" "}
                        {new Date(plan.startDate + "T12:00:00").toLocaleDateString("ru-RU")}{" "}
                        · {view.items.length} приёмов пищи
                    </p>
                </div>
                <div className="heading-actions">
                    <a
                        className="secondary"
                        href={"#plan/" + id + (shoppingMode ? "" : "/shopping")}
                    >
                        {shoppingMode ? "Вернуться к меню" : "Список покупок ↗"}
                    </a>
                    {plan.state !== "SAVED" && (
                        <button
                            className="primary"
                            disabled={busy || view.hasConflicts}
                            onClick={() =>
                                mutate("/save", "POST", {expectedRevision: plan.revision})
                            }
                        >
                            Сохранить меню
                        </button>
                    )}
                </div>
            </div>
            {view.hasConflicts && (
                <div className="notice error" role="alert">
                    В меню есть блюда, которые конфликтуют с текущими ограничениями.
                    Замените отмеченные позиции перед сохранением.
                </div>
            )}
            {view.warnings.includes("REPEATED_DISHES") && (
                <div className="notice">
                    Некоторые блюда повторяются. Добавьте больше понравившихся вариантов
                    для разнообразия.
                </div>
            )}
            {shoppingMode ? (
                <>
                    <div className="shopping-summary">
                        <h2>Список покупок</h2>
                        <strong>{money(shopping?.totalCost || 0)}</strong>
                    </div>
                    <p className="muted">
                        Исходные ингредиенты по граммам. Справочные цены из меню; упаковки и
                        акции не учитываются.
                    </p>
                    <div className="panel shopping-list">
                        {shopping?.items.map((i) => (
                            <label
                                key={i.ingredientId}
                                className={checked.includes(i.ingredientId) ? "bought" : ""}
                            >
                                <input
                                    type="checkbox"
                                    checked={checked.includes(i.ingredientId)}
                                    onChange={() =>
                                        setChecked(
                                            checked.includes(i.ingredientId)
                                                ? checked.filter((v) => v !== i.ingredientId)
                                                : [...checked, i.ingredientId],
                                        )
                                    }
                                />
                                <span>
                  {i.name}
                                    <small>
                    Цены от{" "}
                                        {i.priceDates
                                            .map((d) => new Date(d).toLocaleDateString("ru-RU"))
                                            .join(", ")}
                  </small>
                </span>
                                <b>{number(i.grams, 1)} г</b>
                                <strong>{money(i.cost)}</strong>
                            </label>
                        ))}
                    </div>
                </>
            ) : (
                <>
                    <div className="day-tabs" aria-label="Дни рациона">
                        {Array.from({length: plan.daysCount}, (_, i) => (
                            <button
                                key={i}
                                className={day === i + 1 ? "selected" : ""}
                                onClick={() => setDay(i + 1)}
                            >
                                <small>День {i + 1}</small>
                                <strong>
                                    {new Date(
                                        new Date(plan.startDate + "T12:00:00").getTime() +
                                        i * 86400000,
                                    ).toLocaleDateString("ru-RU", {
                                        day: "numeric",
                                        month: "short",
                                    })}
                                </strong>
                            </button>
                        ))}
                    </div>
                    <div className="day-summary">
                        <div>
                            <span className="eyebrow">ИТОГО ЗА ДЕНЬ {day}</span>
                            <strong>{money(totals?.cost || 0)}</strong>
                        </div>
                        {totals && <Macro value={totals.nutrition}/>}
                    </div>
                    <div className="menu-items">
                        {view.items
                            .filter((i) => i.dayIndex === day)
                            .map((item) => (
                                <article
                                    key={item.id}
                                    className={
                                        "menu-item " + (item.conflicts.length ? "has-conflict" : "")
                                    }
                                >
                                    <div className="meal-label">{meals[item.mealType]}</div>
                                    <button
                                        className="menu-photo"
                                        onClick={() => openDish(item.dishId, id, item.id)}
                                    >
                                        <FoodImage dish={item}/>
                                    </button>
                                    <div className="menu-copy">
                                        <button
                                            className="title-button"
                                            onClick={() => openDish(item.dishId, id, item.id)}
                                        >
                                            <h2>{item.name}</h2>
                                        </button>
                                        {item.repeated && (
                                            <span className="repeat-label">↺ Повтор в рационе</span>
                                        )}
                                        {item.conflicts.length > 0 && (
                                            <p className="conflict">
                                                {item.conflicts.map((r) => reasons[r] || r).join(". ")}
                                            </p>
                                        )}
                                        <Macro value={item.nutrition}/>
                                        <details>
                                            <summary>Показатели на 100 г</summary>
                                            <Macro value={item.nutrition100g}/>
                                            <small>
                                                По ссылке открывается сохранённая версия рецепта. Цены и
                                                расчёты относятся к этому меню.
                                            </small>
                                        </details>
                                    </div>
                                    <div className="menu-edit">
                                        <strong>{money(item.cost)}</strong>
                                        <form
                                            key={plan.revision}
                                            onSubmit={(e) => {
                                                e.preventDefault();
                                                const grams = new FormData(e.currentTarget).get(
                                                    "grams",
                                                );
                                                mutate("/items/" + item.id, "PATCH", {
                                                    expectedRevision: plan.revision,
                                                    portionGrams: String(grams),
                                                });
                                            }}
                                        >
                                            <label>
                                                Порция, г
                                                <input
                                                    name="grams"
                                                    aria-label={"Порция: " + item.name}
                                                    type="number"
                                                    required
                                                    min="1"
                                                    max="2000"
                                                    step="0.001"
                                                    defaultValue={item.portionGrams}
                                                />
                                            </label>
                                            <button
                                                className="text-button"
                                                disabled={busy || item.conflicts.length > 0}
                                            >
                                                Применить
                                            </button>
                                        </form>
                                        <button
                                            className="secondary"
                                            disabled={busy}
                                            onClick={() =>
                                                run(async () => {
                                                    const p = await api<Page<Dish>>(
                                                        "/meal-plans/" +
                                                        id +
                                                        "/items/" +
                                                        item.id +
                                                        "/alternatives?limit=50",
                                                    );
                                                    setAlternatives({item, dishes: p.items});
                                                })
                                            }
                                        >
                                            Заменить ↺
                                        </button>
                                    </div>
                                </article>
                            ))}
                    </div>
                    <div className="period-total">
                        <div>
              <span className="eyebrow">
                ВЕСЬ РАЦИОН · {plan.daysCount} ДН.
              </span>
                            <h2>{money(view.totals.cost)}</h2>
                        </div>
                        <Macro value={view.totals.nutrition}/>
                    </div>
                </>
            )}
            <button
                className="text-button delete-plan"
                disabled={busy}
                onClick={() => {
                    if (confirm("Удалить этот рацион?"))
                        run(async () => {
                            await api(
                                "/meal-plans/" + id + "?expectedRevision=" + plan.revision,
                                "DELETE",
                            );
                            go("plans");
                        });
                }}
            >
                Удалить рацион
            </button>
            <dialog ref={replaceDialog} onCancel={() => setAlternatives(null)}>
                <div className="dialog-body">
                    <button
                        className="close-dialog"
                        onClick={() => setAlternatives(null)}
                        aria-label="Закрыть замены"
                    >
                        ×
                    </button>
                    <span className="eyebrow">
            {alternatives && meals[alternatives.item.mealType]}
          </span>
                    <h2>Что приготовим вместо?</h2>
                    <p>
                        Только ваши разрешённые LIKE. Новая порция указана под названием.
                    </p>
                    {alternatives?.dishes.map((d) => (
                        <button
                            className="alternative"
                            key={d.id}
                            disabled={busy}
                            onClick={() =>
                                run(async () => {
                                    try {
                                        setView(
                                            await api<PlanView>(
                                                "/meal-plans/" + id + "/items/" + alternatives.item.id,
                                                "PATCH",
                                                {expectedRevision: plan.revision, dishId: d.id},
                                            ),
                                        );
                                        setAlternatives(null);
                                    } catch (e) {
                                        await reload();
                                        throw e;
                                    }
                                })
                            }
                        >
                            <FoodImage dish={d} caption={false}/>
                            <span>
                <strong>{d.name}</strong>
                                {/\.(jpg|jpeg|png|webp)$/i.test(d.imagePath) && <small>Фото похожего блюда</small>}
                                <small>
                  Порция {number(d.defaultPortionGrams, 1)} г ·{" "}
                                    {money(d.cost100g)} / 100 г
                </small>
              </span>
                            <span>→</span>
                        </button>
                    ))}
                    {!alternatives?.dishes.length && (
                        <p>
                            Подходящих замен нет. Добавьте понравившиеся блюда в этой
                            категории.
                        </p>
                    )}
                </div>
            </dialog>
        </section>
    );
}

createRoot(document.getElementById("root")!).render(<App/>);
