package ru.foodmanager.controller.page;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import ru.foodmanager.service.IngredientAdminService;

import java.util.UUID;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin/ingredients")
class IngredientPageController {
    private final IngredientAdminService ingredients;

    IngredientPageController(IngredientAdminService ingredients) {
        this.ingredients = ingredients;
    }

    @GetMapping
    String list(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "0") int page, Model model) {
        if (q.length() > 160 || page < 0) throw new IllegalArgumentException();
        model.addAttribute("result", ingredients.search(q.strip(), page));
        model.addAttribute("query", q);
        model.addAttribute("page", page);
        return "admin/ingredients";
    }

    @GetMapping("/new")
    String create(Model model) {
        model.addAttribute("choices", ingredients.allergenChoices());
        model.addAttribute("allergens", java.util.Map.of());
        return "admin/ingredient";
    }

    @GetMapping("/{id}")
    String detail(@PathVariable UUID id, Model model) {
        var details = ingredients.read(id);
        model.addAttribute("ingredient", details.ingredient());
        model.addAttribute("prices", details.prices());
        model.addAttribute("choices", ingredients.allergenChoices());
        model.addAttribute("allergens", details.allergens().stream().collect(
                Collectors.toMap(allergen -> allergen.code(), allergen -> allergen.presence())));
        return "admin/ingredient";
    }
}
