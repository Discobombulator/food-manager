package ru.foodmanager.controller.page;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.model.MealType;
import ru.foodmanager.service.DishAdminService;

import java.util.UUID;

@Controller
@RequestMapping("/admin/dishes")
class DishPageController {
    private final DishAdminService dishes;

    DishPageController(DishAdminService dishes) {
        this.dishes = dishes;
    }

    @GetMapping
    String list(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "0") int page, Model model) {
        if (q.length() > 160 || page < 0) throw new IllegalArgumentException();
        model.addAttribute("result", dishes.search(q.strip(), page));
        model.addAttribute("query", q);
        model.addAttribute("page", page);
        return "admin/dishes";
    }

    @GetMapping("/{id}")
    String detail(@PathVariable UUID id, Model model) {
        model.addAttribute("details", dishes.read(id));
        return "admin/dish";
    }

    @GetMapping("/new")
    String create(Model model) {
        return editor(model);
    }

    @GetMapping("/coverage")
    String coverage(Model model) {
        model.addAttribute("coverage", dishes.coverage());
        return "admin/catalog-coverage";
    }

    @GetMapping("/{id}/versions/{versionId}/edit")
    String edit(@PathVariable UUID id, @PathVariable UUID versionId, Model model) {
        var version = dishes.readVersion(id, versionId);
        model.addAttribute("dishId", id);
        model.addAttribute("version", version.version());
        model.addAttribute("recipe", version.recipe());
        return editor(model);
    }

    private String editor(Model model) {
        model.addAttribute("choices", dishes.choices());
        model.addAttribute("mealTypes", MealType.values());
        return "admin/dish-edit";
    }
    @PostMapping("/{id}/versions/{versionId}/publish")
    String publish(@PathVariable UUID id, @PathVariable UUID versionId, @RequestParam long lockVersion,
                   Model model, HttpServletResponse response) {
        return change(id, model, response, () -> dishes.publish(id, versionId, lockVersion));
    }

    @PostMapping("/{id}/versions/{versionId}/archive")
    String archive(@PathVariable UUID id, @PathVariable UUID versionId, Model model, HttpServletResponse response) {
        return change(id, model, response, () -> dishes.archive(id, versionId));
    }

    @PostMapping("/{id}/versions/{versionId}/delete")
    String delete(@PathVariable UUID id, @PathVariable UUID versionId, @RequestParam long lockVersion,
                  Model model, HttpServletResponse response) {
        return change(id, model, response, () -> dishes.deleteDraft(id, versionId, lockVersion));
    }

    private String change(UUID id, Model model, HttpServletResponse response, Runnable action) {
        try {
            action.run();
            return "redirect:/admin/dishes/" + id;
        } catch (ApiException e) {
            response.setStatus(e.status().value());
            model.addAttribute("error", e.getMessage());
            return detail(id, model);
        }
    }
}
