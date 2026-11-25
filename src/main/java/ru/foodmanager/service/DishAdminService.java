package ru.foodmanager.service;

import org.springframework.core.io.ResourceLoader;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.dto.DishDraftRequest;
import ru.foodmanager.dto.DishVersionView;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.model.MealType;
import ru.foodmanager.repository.CatalogRepository;
import ru.foodmanager.repository.DishAdminRepository;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class DishAdminService {
    private static final int PAGE_SIZE = 50;
    private final DishAdminRepository dishes;
    private final CatalogRepository catalog;
    private final ResourceLoader resources;

    DishAdminService(DishAdminRepository dishes, CatalogRepository catalog, ResourceLoader resources) {
        this.dishes = dishes;
        this.catalog = catalog;
        this.resources = resources;
    }

    @Transactional(readOnly = true)
    public DishPage search(String query, int page) {
        var rows = dishes.search(query, (long) page * PAGE_SIZE, PAGE_SIZE + 1);
        return new DishPage(rows.stream().limit(PAGE_SIZE).toList(), rows.size() > PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public CatalogCoverage coverage() {
        var rows = dishes.coverage();
        var categories = Arrays.stream(MealType.values()).map(type -> {
            var meals = rows.stream().filter(row -> type.name().equals(row.primaryFeedType())).toList();
            Map<Group, Long> groups = meals.stream().filter(row -> row.groupCode() != null)
                    .collect(Collectors.groupingBy(row -> new Group(row.groupCode(), row.groupName()), Collectors.counting()));
            long easy = meals.stream().filter(row -> row.difficulty() <= 1).count();
            long quick = meals.stream().filter(row -> row.cookMinutes() <= 20).count();
            long groupsWithFive = groups.values().stream().filter(size -> size >= 5).count();
            long missingGroup = meals.stream().filter(row -> row.groupName() == null).count();
            boolean shareLimitExceeded = groups.values().stream().anyMatch(size -> size * 100 > meals.size() * 30L);
            var counts = groups.entrySet().stream().map(entry -> new GroupCount(entry.getKey().name(), entry.getValue()))
                    .sorted(java.util.Comparator.comparing(GroupCount::name)).toList();
            return new CategoryCoverage(type, meals.size(), easy, quick, counts, groupsWithFive, missingGroup, shareLimitExceeded);
        }).toList();
        return new CatalogCoverage(rows.size(), rows.size() - categories.stream().mapToInt(CategoryCoverage::count).sum(), categories);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DishDetails read(UUID dishId) {
        var dish = dishes.findDish(dishId).orElseThrow(
                () -> new ApiException(HttpStatus.NOT_FOUND, "DISH_NOT_FOUND", "Блюдо не найдено"));
        return new DishDetails(dish, dishes.versions(dishId));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DishAdminRepository.RecipeVersion readVersion(UUID dishId, UUID versionId) {
        return dishes.recipe(dishId, versionId).orElseThrow(
                () -> new ApiException(HttpStatus.NOT_FOUND, "VERSION_NOT_FOUND", "Версия блюда не найдена"));
    }

    @Transactional(readOnly = true)
    public RecipeChoices choices() {
        return new RecipeChoices(dishes.ingredientChoices(), dishes.tagChoices(), dishes.groupChoices());
    }

    @Transactional
    public CreatedDraft create(String code, DishDraftRequest recipe) {
        validate(recipe);
        catalog.lockForPublication();
        UUID dishId = UUID.randomUUID();
        if (!dishes.createDish(dishId, code))
            throw new ApiException(HttpStatus.CONFLICT, "DISH_CODE_EXISTS", "Блюдо с таким кодом уже существует");
        validateReferences(recipe);
        return new CreatedDraft(dishId, dishes.createDraft(dishId, recipe));
    }

    @Transactional
    public CreatedDraft createVersion(UUID dishId, DishDraftRequest recipe) {
        validate(recipe);
        dishes.lockDish(dishId).orElseThrow(
                () -> new ApiException(HttpStatus.NOT_FOUND, "DISH_NOT_FOUND", "Блюдо не найдено"));
        validateReferences(recipe);
        return new CreatedDraft(dishId, dishes.createDraft(dishId, recipe));
    }

    @Transactional
    public DishVersionView replace(UUID dishId, UUID versionId, long lockVersion, DishDraftRequest recipe) {
        validate(recipe);
        requireDraft(dishId, versionId, lockVersion);
        validateReferences(recipe);
        return dishes.replaceDraft(versionId, recipe);
    }

    private void validate(DishDraftRequest recipe) {
        if (!recipe.mealTypes().contains(recipe.primaryFeedType()))
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PRIMARY_MEAL", "Основная категория должна входить в категории блюда");
        if (recipe.ingredients().stream().map(DishDraftRequest.Amount::ingredientId).distinct().count()
                != recipe.ingredients().size())
            throw new ApiException(HttpStatus.BAD_REQUEST, "DUPLICATE_INGREDIENT", "Укажите каждый ингредиент один раз");
    }

    private void validateReferences(DishDraftRequest recipe) {
        var ids = recipe.ingredients().stream().map(DishDraftRequest.Amount::ingredientId).toList();
        if (dishes.countActiveIngredients(ids) != ids.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_INGREDIENT", "Ингредиент отсутствует или деактивирован");
        }
        if (!recipe.tagIds().isEmpty() && dishes.countKnownTags(recipe.tagIds()) != recipe.tagIds().size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_TAG", "Тег не найден");
        }
    }

    private void requireDraft(UUID dishId, UUID versionId, long lockVersion) {
        var version = lockVersion(dishId, versionId);
        if (!version.state().equals("DRAFT"))
            throw new ApiException(HttpStatus.CONFLICT, "DRAFT_REQUIRED", "Эта операция доступна только для черновика");
        if (version.lockVersion() != lockVersion)
            throw new ApiException(HttpStatus.CONFLICT, "VERSION_CONFLICT", "Черновик изменился. Откройте его заново.");
    }

    private DishVersionView lockVersion(UUID dishId, UUID versionId) {
        return dishes.lockVersion(dishId, versionId).orElseThrow(
                () -> new ApiException(HttpStatus.NOT_FOUND, "VERSION_NOT_FOUND", "Версия блюда не найдена"));
    }

    @Transactional
    public DishVersionView publish(UUID dishId, UUID versionId, long lockVersion) {
        // Match the import lock order: catalog, dish, version, then catalog revision.
        catalog.lockForPublication();
        requireDraft(dishId, versionId, lockVersion);
        var publication = dishes.publication(versionId);
        if (publication.groupCount() != 1)
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CATALOG_GROUP", "Выберите одну основную группу блюда");
        if (publication.primaryFeedType() == null)
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PRIMARY_MEAL", "Выберите основную категорию блюда");
        if (!CatalogImportService.validRecipeImage(resources, publication.imagePath()))
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_RECIPE_IMAGE", "Выберите существующее фото блюда");
        if (publication.zeroPortionMass())
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PORTION_MASS", "Масса ингредиента в стандартной порции округляется до нуля");
        try {
            var version = dishes.publish(dishId, versionId, publication.primaryFeedType()).orElseThrow(
                    () -> new ApiException(HttpStatus.CONFLICT, "DRAFT_REQUIRED", "Эта операция доступна только для черновика"));
            catalog.incrementRevision();
            return version;
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "RECIPE_INCOMPLETE",
                    "Проверьте состав, категории, шаги, источник КБЖУ, данные фото и цены ингредиентов");
        }
    }

    @Transactional
    public void archive(UUID dishId, UUID versionId) {
        catalog.lockForPublication();
        if (!lockVersion(dishId, versionId).state().equals("PUBLISHED"))
            throw new ApiException(HttpStatus.CONFLICT, "PUBLICATION_REQUIRED", "Архивировать можно текущую опубликованную версию");
        dishes.archive(dishId);
        catalog.incrementRevision();
    }

    @Transactional
    public void deleteDraft(UUID dishId, UUID versionId, long lockVersion) {
        requireDraft(dishId, versionId, lockVersion);
        try {
            dishes.deleteDraft(versionId);
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "VERSION_IN_USE", "На черновик ссылаются другие записи");
        }
    }

    public record DishDetails(DishAdminRepository.Dish dish, List<DishVersionView> versions) {}

    public record DishPage(List<DishAdminRepository.ListEntry> items, boolean more) {}

    private static final int CATALOG_TARGET = 150;

    public record CatalogCoverage(int count, int missingCategory, List<CategoryCoverage> categories) {
        public int target() {
            return CATALOG_TARGET;
        }
    }

    private record Group(String code, String name) {}

    public record GroupCount(String name, long count) {}

    public record CategoryCoverage(MealType type, int count, long easy, long quick, List<GroupCount> groups,
                                   long groupsWithFive, long missingGroup, boolean shareLimitExceeded) {
        public int missingDishes() {
            int target = switch (type) {
                case BREAKFAST, SNACK -> 38;
                case LUNCH, DINNER -> 37;
            };
            return Math.max(0, target - count);
        }
    }

    public record CreatedDraft(UUID dishId, DishVersionView version) {}

    public record RecipeChoices(List<DishAdminRepository.Choice> ingredients, List<DishAdminRepository.Choice> tags,
                                List<DishAdminRepository.Choice> groups) {}
}
