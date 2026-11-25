package ru.foodmanager.controller.page;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import ru.foodmanager.controller.api.PlanningController;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.security.AttemptLimiter;
import ru.foodmanager.service.PlanningService;

import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;

@Controller
public class PlanPageController {
    private final PlanningService plans;
    private final AttemptLimiter limiter;
    private final Clock clock;

    public PlanPageController(PlanningService plans, AttemptLimiter limiter, Clock clock) {
        this.plans = plans;
        this.limiter = limiter;
        this.clock = clock;
    }

    @GetMapping("/plans/{id}/items/{item}/recipe")
    String recipe(Principal principal, HttpServletResponse response, Model model,
                  @PathVariable UUID id, @PathVariable UUID item) {
        if (principal == null) return denied(response);
        model.addAttribute("dish", plans.recipe(user(principal), id, item));
        model.addAttribute("planId", id);
        return "discovery/recipe";
    }

    @GetMapping("/plans")
    String list(Principal principal, HttpServletResponse response, Model model,
                @RequestParam(required = false) String cursor) {
        if (principal == null) return denied(response);
        model.addAttribute("page", plans.list(user(principal), cursor, 20));
        model.addAttribute("readiness", plans.readiness(user(principal)));
        model.addAttribute("today", LocalDate.now(clock));
        model.addAttribute("requestKey", UUID.randomUUID());
        return "plans/list";
    }

    @PostMapping("/plans/generate")
    String generate(Principal principal, @RequestParam UUID requestKey,
                    @Valid @ModelAttribute PlanningController.Generate body) {
        UUID user = user(principal);
        limiter.generation(user);
        return planRedirect(plans.generate(user, body.startDate(), body.daysCount(), requestKey).view());
    }

    @PostMapping("/plans/{id}/items/{item}")
    String edit(Principal principal, @PathVariable UUID id, @PathVariable UUID item,
                @Valid @ModelAttribute PlanningController.Patch body) {
        return planRedirect(plans.patch(user(principal), id, item, body.expectedRevision(), body.portionGrams(), body.dishId()));
    }

    @GetMapping("/plans/{id}/items/{item}/alternatives")
    String alternatives(Principal principal, HttpServletResponse response, Model model,
                        @PathVariable UUID id, @PathVariable UUID item, @RequestParam(required = false) String cursor) {
        if (principal == null) return denied(response);
        var view = plans.read(user(principal), id);
        model.addAttribute("plan", view.plan());
        model.addAttribute("itemId", item);
        model.addAttribute("page", plans.alternatives(user(principal), id, item, cursor, 20));
        return "plans/alternatives";
    }

    @PostMapping("/plans/{id}/save")
    String save(Principal principal, @PathVariable UUID id, @Valid @ModelAttribute PlanningController.Revision body) {
        return planRedirect(plans.save(user(principal), id, body.expectedRevision()));
    }

    @PostMapping("/plans/{id}/delete")
    String delete(Principal principal, @PathVariable UUID id, @Valid @ModelAttribute PlanningController.Revision body) {
        plans.delete(user(principal), id, body.expectedRevision());
        return "redirect:/plans";
    }

    @ExceptionHandler(ApiException.class)
    String error(ApiException error, HttpServletResponse response, Model model) {
        response.setStatus(error.status().value());
        model.addAttribute("message", error.getMessage());
        return "plans/error";
    }

    private static String planRedirect(PlanningService.View view) {
        return "redirect:/plans/" + view.plan().id();
    }

    @GetMapping("/plans/{id}")
    String detail(Principal principal, HttpServletResponse response, Model model, @PathVariable UUID id) {
        if (principal == null) return denied(response);
        model.addAttribute("view", plans.read(user(principal), id));
        return "plans/detail";
    }

    @GetMapping("/plans/{id}/shopping")
    String shopping(Principal principal, HttpServletResponse response, Model model, @PathVariable UUID id) {
        if (principal == null) return denied(response);
        model.addAttribute("planId", id);
        model.addAttribute("shopping", plans.shopping(user(principal), id));
        return "plans/shopping";
    }

    private static UUID user(Principal principal) {
        return UUID.fromString(principal.getName());
    }

    private static String denied(HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return "access-denied";
    }
}
