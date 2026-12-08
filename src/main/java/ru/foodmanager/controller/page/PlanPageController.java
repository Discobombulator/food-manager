package ru.foodmanager.controller.page;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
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
import ru.foodmanager.service.MealDiaryService;
import ru.foodmanager.service.PlanningService;
import ru.foodmanager.service.ShoppingExport;

import java.io.IOException;
import java.security.Principal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

@Controller
public class PlanPageController {
    private final PlanningService plans;
    private final MealDiaryService diary;
    private final ShoppingExport shoppingExport;
    private final AttemptLimiter limiter;
    private final Clock clock;

    public PlanPageController(PlanningService plans, MealDiaryService diary, ShoppingExport shoppingExport,
                              AttemptLimiter limiter, Clock clock) {
        this.plans = plans;
        this.diary = diary;
        this.shoppingExport = shoppingExport;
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

    @GetMapping("/plans/{id}/diary")
    String diary(Principal principal, HttpServletResponse response, Model model, @PathVariable UUID id) {
        if (principal == null) return denied(response);
        model.addAttribute("period", diary.period(user(principal), id));
        return "plans/diary";
    }

    @PostMapping("/plans/{id}/diary/{item}")
    String recordMeal(Principal principal, @PathVariable UUID id, @PathVariable UUID item,
                      @Valid @ModelAttribute ConsumedMeal meal) {
        return diaryRedirect(id, diary.record(user(principal), id, item, meal.version(), meal.grams()));
    }

    @PostMapping("/plans/{id}/diary/{item}/clear")
    String clearMeal(Principal principal, @PathVariable UUID id, @PathVariable UUID item, @RequestParam UUID version) {
        return diaryRedirect(id, diary.record(user(principal), id, item, version, 0));
    }

    private static String diaryRedirect(UUID plan, LocalDate date) {
        return "redirect:/plans/" + plan + "/diary#day-" + date;
    }

    @GetMapping("/plans/calendar")
    String calendar(Principal principal, HttpServletResponse response, Model model,
                    @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        if (principal == null) return denied(response);
        var today = LocalDate.now(clock);
        var calendar = diary.calendar(user(principal), date == null ? today : date);
        model.addAttribute("calendar", calendar);
        model.addAttribute("today", today);
        model.addAttribute("monthTitle", calendar.month().format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.forLanguageTag("ru"))));
        return "plans/calendar";
    }

    record ConsumedMeal(@NotNull UUID version, @NotNull @Min(0) @Max(2000) Integer grams) {}

    @GetMapping("/plans/{id}/shopping")
    String shopping(Principal principal, HttpServletResponse response, Model model, @PathVariable UUID id) {
        if (principal == null) return denied(response);
        model.addAttribute("planId", id);
        model.addAttribute("shopping", plans.shopping(user(principal), id));
        return "plans/shopping";
    }

    @GetMapping("/plans/{id}/shopping/export")
    ResponseEntity<byte[]> exportShopping(Principal principal, @PathVariable UUID id,
                                          @RequestParam ShoppingExport.Format format) throws IOException {
        var data = shoppingExport.export(plans.shopping(user(principal), id), format);
        var filename = "shopping-list." + format.name().toLowerCase(Locale.ROOT);
        return ResponseEntity.ok().contentType(format.mediaType()).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(data);
    }

    private static UUID user(Principal principal) {
        return UUID.fromString(principal.getName());
    }

    private static String denied(HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return "access-denied";
    }
}
