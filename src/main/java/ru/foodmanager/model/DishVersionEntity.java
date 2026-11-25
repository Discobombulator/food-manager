package ru.foodmanager.model;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.ListIndexBase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "dish_versions")
public class DishVersionEntity {
    @Id
    private UUID id;
    @Column(nullable = false, updatable = false)
    private UUID dishId;
    @Column(nullable = false, updatable = false)
    private int versionNo;
    @Version
    @Column(nullable = false)
    private Long lockVersion;
    @Column(nullable = false)
    private String state;
    private Instant publishedAt;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private String description;
    @Column(nullable = false)
    private short difficulty;
    @Column(nullable = false)
    private int cookMinutes;
    @Column(nullable = false, columnDefinition = "positive_mass")
    private BigDecimal yieldGrams;
    @Column(nullable = false, columnDefinition = "positive_mass")
    private BigDecimal defaultPortionGrams;
    @Column(name = "kcal_100g", nullable = false, columnDefinition = "nutrition_amount")
    private BigDecimal kcal;
    @Column(name = "protein_100g", nullable = false, columnDefinition = "nutrition_amount")
    private BigDecimal protein;
    @Column(name = "fat_100g", nullable = false, columnDefinition = "nutrition_amount")
    private BigDecimal fat;
    @Column(name = "carbs_100g", nullable = false, columnDefinition = "nutrition_amount")
    private BigDecimal carbs;
    @Column(nullable = false)
    private String nutritionBasis;
    @Column(nullable = false)
    private String imagePath;
    @Column(nullable = false)
    private String imageAlt;
    @Column(nullable = false)
    private String imageSource;
    @Column(nullable = false)
    private String imageLicense;
    @Enumerated(EnumType.STRING)
    private MealType draftPrimaryFeedType;

    @ElementCollection
    @CollectionTable(name = "dish_ingredients", joinColumns = @JoinColumn(name = "dish_version_id"))
    @MapKeyColumn(name = "ingredient_id")
    @Column(name = "grams", nullable = false, columnDefinition = "positive_mass")
    private Map<UUID, BigDecimal> ingredients = new HashMap<>();

    @ElementCollection
    @CollectionTable(name = "recipe_steps", joinColumns = @JoinColumn(name = "dish_version_id"))
    @OrderColumn(name = "step_no", nullable = false)
    @ListIndexBase(1)
    @Column(name = "instruction", nullable = false)
    private List<String> steps = new ArrayList<>();

    @ElementCollection
    @CollectionTable(name = "dish_meal_types", joinColumns = @JoinColumn(name = "dish_version_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "meal_type", nullable = false)
    private Set<MealType> mealTypes = new HashSet<>();

    @ElementCollection
    @CollectionTable(name = "dish_tags", joinColumns = @JoinColumn(name = "dish_version_id"))
    @Column(name = "tag_id", nullable = false)
    private Set<UUID> tags = new HashSet<>();

    protected DishVersionEntity() {}

    public DishVersionEntity(UUID id, UUID dishId, int versionNo, Draft recipe) {
        this.id = id;
        this.dishId = dishId;
        this.versionNo = versionNo;
        this.state = "DRAFT";
        replace(recipe);
    }

    public void replace(Draft recipe) {
        name = recipe.name();
        description = recipe.description();
        difficulty = recipe.difficulty();
        cookMinutes = recipe.cookMinutes();
        yieldGrams = recipe.yieldGrams();
        defaultPortionGrams = recipe.portionGrams();
        kcal = recipe.kcal();
        protein = recipe.protein();
        fat = recipe.fat();
        carbs = recipe.carbs();
        nutritionBasis = recipe.nutritionBasis();
        imagePath = recipe.imagePath();
        imageAlt = recipe.imageAlt();
        imageSource = recipe.imageSource();
        imageLicense = recipe.imageLicense();
        draftPrimaryFeedType = recipe.primaryFeedType();
        ingredients.clear();
        ingredients.putAll(recipe.ingredients());
        steps.clear();
        steps.addAll(recipe.steps());
        mealTypes.clear();
        mealTypes.addAll(recipe.mealTypes());
        tags.clear();
        tags.addAll(recipe.tagIds());
    }

    public long revision() {
        return lockVersion;
    }

    public UUID id() {
        return id;
    }

    public int versionNo() {
        return versionNo;
    }

    public String name() {
        return name;
    }

    public String state() {
        return state;
    }

    public record Draft(String name, String description, short difficulty, int cookMinutes, BigDecimal yieldGrams,
                        BigDecimal portionGrams, BigDecimal kcal, BigDecimal protein, BigDecimal fat, BigDecimal carbs,
                        String nutritionBasis, String imagePath, String imageAlt, String imageSource, String imageLicense,
                        Set<MealType> mealTypes, MealType primaryFeedType, Map<UUID, BigDecimal> ingredients,
                        List<String> steps, Set<UUID> tagIds) {}
}
