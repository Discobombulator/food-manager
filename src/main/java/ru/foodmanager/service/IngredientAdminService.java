package ru.foodmanager.service;

import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.model.AllergenPresence;
import ru.foodmanager.model.IngredientEntity;
import ru.foodmanager.repository.CatalogRepository;
import ru.foodmanager.repository.IngredientAdminRepository;
import ru.foodmanager.repository.IngredientJpaRepository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class IngredientAdminService {
    private static final int PAGE_SIZE = 50;
    private final IngredientAdminRepository ingredients;
    private final IngredientJpaRepository entities;
    private final CatalogRepository catalog;

    IngredientAdminService(IngredientAdminRepository ingredients, IngredientJpaRepository entities, CatalogRepository catalog) {
        this.ingredients = ingredients;
        this.entities = entities;
        this.catalog = catalog;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Details read(UUID id) {
        return details(id);
    }

    @Transactional(readOnly = true)
    public Page search(String query, int page) {
        var rows = ingredients.search(query, (long) page * PAGE_SIZE, PAGE_SIZE + 1);
        return new Page(rows.stream().limit(PAGE_SIZE).toList(), rows.size() > PAGE_SIZE);
    }

    @Transactional(readOnly = true)
    public List<IngredientAdminRepository.AllergenChoice> allergenChoices() {
        return ingredients.allergenChoices();
    }

    @Transactional
    public Details create(String code, Fields fields) {
        catalog.lockForPublication();
        UUID id = UUID.randomUUID();
        if (entities.existsByCode(code))
            throw new ApiException(HttpStatus.CONFLICT, "INGREDIENT_CODE_EXISTS", "Этот код ингредиента уже используется");
        entities.saveAndFlush(new IngredientEntity(id, code, entityFields(fields)));
        replaceAllergens(id, fields.allergens());
        catalog.incrementRevision();
        return details(id);
    }

    @Transactional
    public Details update(UUID id, Fields fields) {
        var ingredient = lock(id);
        ingredient.update(entityFields(fields));
        replaceAllergens(id, fields.allergens());
        catalog.incrementRevision();
        return details(id);
    }

    @Transactional
    public void addPrice(UUID id, NewPrice price) {
        lock(id);
        if (!ingredients.appendPrice(id, price.amount(), price.effectiveAt(), price.source()))
            throw new ApiException(HttpStatus.CONFLICT, "PRICE_DATE_EXISTS", "На эту дату уже назначена цена");
        catalog.incrementRevision();
    }

    @Transactional
    public void remove(UUID id) {
        var ingredient = lock(id);
        if (ingredients.referenced(id)) {
            ingredient.deactivate();
        } else {
            ingredients.replaceAllergens(id, Map.of());
            entities.delete(ingredient);
        }
        catalog.incrementRevision();
    }

    private void replaceAllergens(UUID id, Map<String, AllergenPresence> allergens) {
        if (!ingredients.replaceAllergens(id, allergens)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_ALLERGEN", "Неизвестный аллерген");
        }
    }

    private Details details(UUID id) {
        var ingredient = entities.findById(id).orElseThrow(IngredientAdminService::notFound);
        return new Details(ingredientView(ingredient), ingredients.allergens(id), ingredients.prices(id));
    }

    private IngredientEntity lock(UUID id) {
        catalog.lockForPublication();
        return entities.findForUpdate(id).orElseThrow(IngredientAdminService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "INGREDIENT_NOT_FOUND", "Ингредиент не найден");
    }


    public record Fields(
            @NotBlank @Size(max = 160) String name,
            @NotNull @PositiveOrZero @Digits(integer = 8, fraction = 4) BigDecimal kcal,
            @NotNull @PositiveOrZero @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal protein,
            @NotNull @PositiveOrZero @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal fat,
            @NotNull @PositiveOrZero @DecimalMax("100") @Digits(integer = 3, fraction = 4) BigDecimal carbs,
            @NotBlank @Size(max = 4000) String nutritionSource,
            @NotNull Boolean allergenReviewed,
            @NotNull Boolean active,
            @NotNull @Size(max = 100) Map<@NotBlank String, @NotNull AllergenPresence> allergens) {}

    public record NewPrice(@NotNull @PositiveOrZero @Digits(integer = 10, fraction = 4) BigDecimal amount,
                    @NotNull OffsetDateTime effectiveAt, @NotBlank @Size(max = 4000) String source) {}

    public record Details(IngredientAdminRepository.Ingredient ingredient, List<IngredientAdminRepository.Allergen> allergens,
                   List<IngredientAdminRepository.Price> prices) {}

    record Page(List<IngredientAdminRepository.Entry> items, boolean more) {}

    private static IngredientAdminRepository.Ingredient ingredientView(IngredientEntity entity) {
        return new IngredientAdminRepository.Ingredient(entity.id(), entity.code(), entity.name(), entity.kcal(), entity.protein(), entity.fat(), entity.carbs(),
                entity.nutritionSource(), entity.allergenReviewed(), entity.active());
    }

    private static IngredientEntity.Fields entityFields(Fields fields) {
        return new IngredientEntity.Fields(fields.name(), fields.kcal(), fields.protein(), fields.fat(), fields.carbs(),
                fields.nutritionSource(), fields.allergenReviewed(), fields.active());
    }
}
