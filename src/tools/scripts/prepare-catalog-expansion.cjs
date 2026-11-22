const fs = require("node:fs");
const path = require("node:path");
const crypto = require("node:crypto");
const root = path.resolve(__dirname, "../../..");
const read = file => fs.readFileSync(path.join(root, file), "utf8");
const json = file => JSON.parse(read(file));
const directory = "src/tools/content/";
const cache = ".cache/catalog-sources/";
const provenance = json(directory + "provenance.json");
const pdf = fs.readFileSync(path.join(root, cache, "recipes-official.pdf"));
const pdfHash = crypto.createHash("sha256").update(pdf).digest("hex");
if (pdfHash !== provenance.recipePrimaryPdfSha256) throw new Error("Unexpected primary PDF checksum");

const primaryText = read(cache + "primary-text.txt");
const mirror = json(cache + "cards.json");
const base = json("src/main/resources/catalog/reference-100.json");
const photoCandidates = json(directory + "catalog-expansion-photo-candidates.json");
const catalogGroups = json(directory + "catalog-expansion-groups.json");
const buildImport = process.argv.includes("--import");
const includeReference = process.argv.includes("--include-reference");
const referenceGroups = json(directory + "catalog-reference-groups.json");
const products = new Map(base.ingredients.map(ingredient => [ingredient.code, ingredient]));
const additions = json(directory + "catalog-expansion-ingredients.json");
const nutrientFields = new Map([["1008", "kcal"], ["1003", "protein"], ["1004", "fat"], ["1005", "carbs"]]);
if (additions.length) {
    const archive = fs.readFileSync(path.join(root, cache, "usda-sr.zip"));
    if (crypto.createHash("sha256").update(archive).digest("hex") !== provenance.nutrientArchiveSha256)
        throw new Error("Unexpected USDA archive checksum");
    const usda = cache + "usda/FoodData_Central_sr_legacy_food_csv_2018-04/";
    const food = read(usda + "food.csv");
    const nutrientRows = read(usda + "food_nutrient.csv");
    const pricing = json(directory + "reference-prices.json");
    const pricePdf = fs.readFileSync(path.join(root, cache, "prices-contract.pdf"));
    if (crypto.createHash("sha256").update(pricePdf).digest("hex") !== pricing.contract.sha256)
        throw new Error("Unexpected price contract checksum");
    for (const item of additions) {
        const inheritedPrice = products.get(item.priceReference);
        if (products.has(item.code) ||
            !food.includes(`"${item.fdcId}","sr_legacy_food","${item.fdcDescription}"`))
            throw new Error("Invalid expansion ingredient: " + item.code);
        const nutrition = {};
        const rows = nutrientRows.matchAll(new RegExp(`^"\\d+","${item.fdcId}","(\\d+)","([\\d.]+)",`, "gm"));
        for (const [, id, amount] of rows)
            if (nutrientFields.has(id)) nutrition[nutrientFields.get(id)] = Number(amount);
        if (Object.keys(nutrition).length !== nutrientFields.size)
            throw new Error("Missing USDA nutrients: " + item.code);
        let price;
        if (inheritedPrice) {
            price = {
                price100g: inheritedPrice.price100g,
                priceEffectiveAt: inheritedPrice.priceEffectiveAt,
                priceSource: inheritedPrice.priceSource + " Использован ориентир по общей товарной категории."
            };
        } else {
            const {page, row, product, rubPerKg} = item.contractPrice;
            const table = read(cache + (page === 12 ? "price-table-page-12.txt" : `price-page-${page}.txt`));
            const expected = `${row} ${product} кг ${rubPerKg.replace(".", ",")}`;
            if (!table.split(/\r?\n/).some(line => line.trim() === expected))
                throw new Error("Price row differs: " + expected);
            price = {
                price100g: Number((Number(rubPerKg) / 10).toFixed(4)),
                priceEffectiveAt: pricing.effectiveAt,
                priceSource: `Справочный ориентир: договор ${pricing.contract.number} от ${pricing.contract.date}, стр. ${page}, поз. ${row}: ${product}, ${rubPerKg} руб./кг. RUB/кг ÷ 10, без учёта отходов. ${item.contractPrice.note ?? ""} ${pricing.contract.url}`
            };
        }
        products.set(item.code, {
            code: item.code, name: item.name, ...nutrition, allergenReviewed: true, allergens: item.allergens,
            source: `USDA FoodData Central SR Legacy, FDC ${item.fdcId}: ${item.fdcDescription}. https://fdc.nal.usda.gov/food-details/${item.fdcId}/nutrients. ${item.allergenNote ?? "Группа аллергенов указана по составу продукта."}`,
            ...price,
        });
    }
}
const codes = new Set(base.dishes.map(dish => dish.code));
const names = new Set(base.dishes.map(dish => dish.name));
const normalize = text => text.toLowerCase().replace(/ё/g, "е").replace(/[\s\u00ad]+/g, "");
const sourceProducts = [
    [/^капустабелокочанная/, "ref_cabbage"],
    [/^картофель/, "ref_potato"],
    [/^морковь(свежая)?$/, "carrot"],
    [/^помидор/, "tomato"],
    [/^лукрепчатый/, "onion"],
    [/^маслорастительное/, "oil"],
    [/^водапитьевая/, "water"],
    [/^молокоцельное/, "ref_milk"],
    [/^маслосливочное/, "ref_butter"],
    [/^сольповаренная/, "salt"],
    [/^(зеленыйгорошек|горошекзеленый)/, "ref_peas"],
    [/^свекла/, "ref_beet"],
    [/^мукапшеничная/, "ref_flour"],
    [/^яблокосвежее/, "ref_apple_peeled"],
    [/^яблокисвежие/, "apple"],
    [/^творогнежирный/, "ref_cottage_nonfat"],
    [/^яйцокуриное/, "egg"],
    [/^овсяныехлопья/, "ref_oats"],
    [/^макаронныеизделия/, "ref_pasta_dry"],
    [/^сыр(голландский|\(твердыхсортов\))/, "ref_cheese"],
    [/^горохлущеный/, "ref_split_peas"],
    [/^томатноепюре/, "ref_tomato_puree"],
    [/^сахар-песок/, "ref_sugar"],
    [/^(соус:)?сметана20%/, "ref_sour_cream"],
    [/^говядина1кат\./, "ref_beef"],
    [/^говядина1катилимясобескостное/, "ref_beef"],
    [/^хлебпшеничный/, "ref_wheat_bread"],
    [/^трескапотрошеная/, "ref_cod"],
    [/^крупарисовая/, "rice"],
    [/^бульонмясной.*иливодапитьевая$/, "water"],
    [/^огурцыконсервированные/, "ref_pickled_cucumber"],
];
const millis = value => Math.round(Number(String(value).replace(",", ".")) * 1000);
const gcd = (a, b) => b === 0 ? a : gcd(b, a % b);
const signature = ingredients => {
    const entries = Object.entries(ingredients).sort(([a], [b]) => a.localeCompare(b));
    const divisor = entries.map(([, grams]) => millis(grams)).reduce(gcd);
    return entries.map(([code, grams]) => code + ":" + millis(grams) / divisor).join(";");
};
const compositions = new Set(base.dishes.map(dish => signature(
    Object.fromEntries(dish.ingredients.map(item => [item.ingredient, item.grams])))));
const headings = [...primaryText.matchAll(/ТЕХНОЛОГИЧЕСКАЯ\s+КАРТА\s+N\s+(\S+)/g)];
const quota = {BREAKFAST: 0, LUNCH: 0, SNACK: 0, DINNER: 0};
for (const dish of base.dishes) quota[dish.primaryFeedType]++;
const classifiedReference = base.dishes.map(dish => {
    const group = referenceGroups[dish.code];
    if (!Object.hasOwn(catalogGroups, group)) throw new Error("Unclassified reference dish: " + dish.code);
    return {...dish, tags: [...dish.tags, group]};
});
if (Object.keys(referenceGroups).length !== classifiedReference.length)
    throw new Error("Reference classification contains unknown codes");

function recipeSource(candidate) {
    if (candidate.sourceEdition === "school-1987") {
        if (!/^\d+$/.test(candidate.card) || !Number.isInteger(candidate.page) || candidate.page < 1)
            throw new Error("Missing printed reference for " + candidate.code);
        return {
            source: "https://djvu.online/file/2miinw1zU9AUD",
            table: "Сборник рецептур блюд для питания школьников, 1987, стр. " + candidate.page,
        };
    }
    if (candidate.sourceEdition) throw new Error("Unknown recipe edition: " + candidate.sourceEdition);
    const card = mirror.find(entry => entry.card.endsWith(" N " + candidate.card));
    const index = headings.findIndex(heading => heading[1] === candidate.card);
    if (!card || index < 0) throw new Error("Missing card " + candidate.card);
    const section = normalize(primaryText.slice(headings[index].index, headings[index + 1]?.index));
    const rows = card.ingredients.slice(2);
    const sourceAmounts = new Map();
    for (const row of rows) {
        if (row.length === 1 || row.slice(1).every(value => !value)) continue;
        if (!section.includes(normalize(row.join("")))) throw new Error("Primary row differs: " + row.join(" | "));
        const label = normalize(row[0]);
        if (label.startsWith("масса") || label.startsWith("выход") || label === "варкакрупнымкуском") continue;
        if (label === "илимясобескостное") {
            if (sourceAmounts.get("ref_beef") !== millis(row[3]))
                throw new Error("Alternative beef amount differs: " + candidate.card);
            continue;
        }
        const sourceCode = sourceProducts.find(([pattern]) => pattern.test(label))?.[1];
        if (!sourceCode || !Number.isFinite(millis(row[3]))) throw new Error("Unmapped source row: " + row.join(" | "));
        sourceAmounts.set(sourceCode, (sourceAmounts.get(sourceCode) ?? 0) + millis(row[3]));
    }
    const yieldRow = rows.find(row => row[0] === "Выход готовой продукции");
    const yieldEntry = yieldRow?.[3].match(/^(\d+(?:[.,]\d+)?)(?:\s*\((\d+)\/(\d+)\))?$/);
    const yieldGrams = yieldEntry && Number(yieldEntry[1].replace(",", "."));
    if (yieldGrams !== candidate.yieldGrams ||
        (yieldEntry[2] !== undefined && Number(yieldEntry[2]) + Number(yieldEntry[3]) !== yieldGrams))
        throw new Error("Unexpected source yield for " + candidate.card);
    if (sourceAmounts.size !== Object.keys(candidate.ingredients).length ||
        Object.entries(candidate.ingredients).some(([code, grams]) => sourceAmounts.get(code) !== millis(grams)))
        throw new Error("Mapped ingredient amounts differ for " + candidate.card);
    return {source: provenance.recipePrimaryPdf, table: provenance.recipeTableMirror + "#" + card.anchor};
}

const replacements = new Map();
const recipes = json(directory + "catalog-expansion-sources.json").map(candidate => {
    if (codes.has(candidate.code) || names.has(candidate.name)) throw new Error("Duplicate " + candidate.code);
    if (!Object.hasOwn(catalogGroups, candidate.catalogGroup)) throw new Error("Unknown group for " + candidate.code);
    codes.add(candidate.code);
    names.add(candidate.name);
    const source = recipeSource(candidate);
    if (candidate.replacesReference) {
        const original = classifiedReference.find(dish => dish.code === candidate.replacesReference);
        if (!original || original.primaryFeedType !== candidate.primaryFeedType || replacements.has(original.code))
            throw new Error("Invalid catalog replacement: " + candidate.code);
        replacements.set(original.code, candidate.code);
        quota[original.primaryFeedType]--;
    }
    const recipeSignature = signature(candidate.ingredients);
    if (compositions.has(recipeSignature)) throw new Error("Duplicate ingredient proportions: " + candidate.code);
    compositions.add(recipeSignature);
    const nutrition = {kcal: 0, protein: 0, fat: 0, carbs: 0};
    const allergens = new Set();
    for (const [code, grams] of Object.entries(candidate.ingredients)) {
        const ingredient = products.get(code);
        if (!ingredient?.allergenReviewed || grams <= 0) throw new Error("Unreviewed ingredient " + code);
        for (const key of Object.keys(nutrition)) nutrition[key] += ingredient[key] * grams / candidate.yieldGrams;
        Object.keys(ingredient.allergens).forEach(allergen => allergens.add(allergen));
    }
    quota[candidate.primaryFeedType]++;
    return {
        ...candidate, portionGrams: candidate.yieldGrams, mealTypes: [candidate.primaryFeedType],
        nutrition100g: Object.fromEntries(Object.entries(nutrition).map(([key, value]) => [key, Number(value.toFixed(4))])),
        allergenGroups: [...allergens].sort(),
        ...source,
        imageStatus: photoCandidates[candidate.code] ? "SOURCE_IDENTIFIED" : "REVIEW_REQUIRED",
        photoCandidate: photoCandidates[candidate.code] ?? null,
    };
});

const report = {status: "DRAFT", primaryPdfSha256: pdfHash, baselineDishes: base.dishes.length,
    candidateDishes: recipes.length, projectedPrimaryTypes: quota, recipes};
fs.writeFileSync(path.join(root, directory, "catalog-expansion-draft.json"), JSON.stringify(report, null, 2) + "\n");
console.log(JSON.stringify({...report, recipes: undefined}, null, 2));

if (buildImport) {
    const dishes = [];
    for (const recipe of recipes) {
        const photo = recipe.photoCandidate;
        if (!photo?.path && !photo?.sha256) continue;
        if (!/^\/images\/photos\/[a-z0-9_]+\.(jpg|png|webp)$/.test(photo.path ?? "") ||
            !/^[a-f0-9]{64}$/.test(photo.sha256 ?? "") ||
            !photo.author || !photo.license || !photo.usage || !photo.changes ||
            !photo.licenseUrl?.startsWith("https://") || !photo.sourcePage?.startsWith("https://"))
            throw new Error("Incomplete verified photo for " + recipe.code);
        const image = fs.readFileSync(path.join(root, "src/main/resources/static", photo.path.slice(1)));
        if (crypto.createHash("sha256").update(image).digest("hex") !== photo.sha256)
            throw new Error("Photo checksum differs for " + recipe.code);
        const imageSource = `Фото похожего блюда: ${photo.title}. Автор: ${photo.author}. Источник: ${photo.sourcePage}. ${photo.usage} ${photo.changes}`;
        const imageLicense = `${photo.license} — ${photo.licenseUrl}`;
        dishes.push({
            code: recipe.code, name: recipe.name,
            description: ["Справочный рецепт по технологической карте. КБЖУ расчётные, стоимость ориентировочная.",
                recipe.sourceNote].filter(Boolean).join(" "),
            difficulty: recipe.difficulty, cookMinutes: recipe.cookMinutes,
            yieldGrams: recipe.yieldGrams, portionGrams: recipe.portionGrams, ...recipe.nutrition100g,
            nutritionBasis: `Техкарта № ${recipe.card}. ${recipe.sourceEdition ? "Источник" : "Первичный PDF"}: ${recipe.source} ; таблица: ${recipe.table} . КБЖУ рассчитаны по справочным значениям USDA SR Legacy на массы съедобных продуктов и нормативный готовый выход. ${imageSource} Лицензия: ${imageLicense}.`,
            imagePath: photo.path, imageAlt: "Фото похожего блюда: " + recipe.name, imageSource, imageLicense,
            primaryFeedType: recipe.primaryFeedType, mealTypes: recipe.mealTypes,
            ingredients: Object.entries(recipe.ingredients).map(([ingredient, grams]) => ({ingredient, grams})),
            steps: recipe.steps, tags: ["home", recipe.catalogGroup],
        });
    }
    if (!dishes.length) throw new Error("No candidates with verified local photos. No import document written.");
    const publishedCodes = new Set(dishes.map(dish => dish.code));
    const retainedReference = classifiedReference.filter(dish => !publishedCodes.has(replacements.get(dish.code)));
    const batch = includeReference ? [...retainedReference, ...dishes] : dishes;
    const used = new Set(batch.flatMap(dish => dish.ingredients.map(item => item.ingredient)));
    const document = {
        schemaVersion: 2, demonstration: true, replaceActive: false,
        ingredients: [...products.values()].filter(item => used.has(item.code)),
        tags: [
            ...base.tags.filter(tag => batch.some(dish => dish.tags.includes(tag.code))),
            ...Object.entries(catalogGroups).map(([code, name]) => ({code, name, category: "CATALOG_GROUP"})),
        ],
        dishes: batch,
    };
    const output = path.join(root, includeReference ? "src/main/resources/catalog/reference-current.json"
        : directory + "catalog-expansion-import.json");
    fs.writeFileSync(output, JSON.stringify(document, null, 2) + "\n");
    console.log(`Prepared ${batch.length} dishes for additive import: ${output}`);
}
