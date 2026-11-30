package ru.foodmanager.controller.page;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ru.foodmanager.controller.api.ProfileController;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.service.AccountService;
import ru.foodmanager.service.ProfileService;

import java.security.Principal;
import java.util.Set;
import java.util.UUID;

@Controller
public class ProfilePageController {
    private final ProfileService profiles;
    private final AccountService accounts;

    public ProfilePageController(ProfileService profiles, AccountService accounts) {
        this.profiles = profiles;
        this.accounts = accounts;
    }

    @GetMapping({"/profile", "/settings"})
    String profile(Principal principal, HttpServletResponse response, Model model) {
        if (principal == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return "access-denied";
        }
        return render(UUID.fromString(principal.getName()), model);
    }

    @PostMapping("/profile")
    String update(Principal principal, @Valid @ModelAttribute("details") ProfileController.Details details,
                  BindingResult errors, HttpServletResponse response, Model model, RedirectAttributes redirect) {
        UUID user = UUID.fromString(principal.getName());
        if (errors.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            model.addAttribute("problem", errors.getAllErrors().getFirst().getDefaultMessage());
            return render(user, model);
        }
        profiles.update(user, details.name(), details.heightCm(), details.weightKg());
        redirect.addFlashAttribute("notice", "Личные данные сохранены.");
        return "redirect:/profile";
    }

    @GetMapping("/onboarding")
    String onboarding(Principal principal, HttpServletResponse response, Model model) {
        if (principal == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return "access-denied";
        }
        UUID user = UUID.fromString(principal.getName());
        var profile = profiles.get(user);
        if (profile.onboardingCompleted()) return "redirect:/discover";
        model.addAttribute("profile", profile);
        model.addAttribute("options", profiles.settingsOptions(user));
        return "onboarding";
    }

    @PostMapping("/onboarding")
    String complete(Principal principal, @Valid @ModelAttribute("details") ProfileController.Details details,
                    BindingResult errors, @RequestParam(required = false) Set<UUID> allergenIds,
                    @RequestParam(required = false) Set<UUID> excludedIngredientIds,
                    @RequestParam(required = false) Set<UUID> preferenceTagIds,
                    HttpServletResponse response, Model model) {
        UUID user = UUID.fromString(principal.getName());
        var allergens = absentAsEmpty(allergenIds);
        var excluded = absentAsEmpty(excludedIngredientIds);
        var preferences = absentAsEmpty(preferenceTagIds);
        if (errors.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            model.addAttribute("problem", errors.getAllErrors().getFirst().getDefaultMessage());
        } else {
            try {
                profiles.completeOnboarding(user, details.name(), details.heightCm(), details.weightKg(),
                        allergens, excluded, preferences);
                return "redirect:/discover";
            } catch (ApiException e) {
                response.setStatus(e.status().value());
                model.addAttribute("problem", e.getMessage());
            }
        }
        model.addAttribute("selectedAllergens", allergens);
        model.addAttribute("selectedIngredients", excluded);
        model.addAttribute("selectedPreferences", preferences);
        return onboarding(principal, response, model);
    }

    @PostMapping("/settings")
    String settings(Principal principal, @RequestParam(required = false) Set<UUID> allergenIds,
                    @RequestParam(required = false) Set<UUID> excludedIngredientIds,
                    @RequestParam(required = false) Set<UUID> preferenceTagIds,
                    HttpServletResponse response, Model model, RedirectAttributes redirect) {
        UUID user = UUID.fromString(principal.getName());
        try {
            var result = profiles.saveFormSettings(user, absentAsEmpty(allergenIds), absentAsEmpty(excludedIngredientIds),
                    absentAsEmpty(preferenceTagIds));
            redirect.addFlashAttribute("notice", "Настройки сохранены. Затронуто сохранённых меню: "
                    + result.affectedSavedPlans() + ".");
            return "redirect:/profile";
        } catch (ApiException e) {
            response.setStatus(e.status().value());
            model.addAttribute("problem", e.getMessage());
            return render(user, model);
        }
    }

    private static Set<UUID> absentAsEmpty(Set<UUID> ids) {
        return ids == null ? Set.of() : ids;
    }

    @PostMapping("/profile/delete")
    String delete(Principal principal, @Valid @ModelAttribute ProfileController.DeleteAccount body,
                  BindingResult errors, HttpServletRequest request, HttpServletResponse response, Model model) {
        UUID user = UUID.fromString(principal.getName());
        if (errors.hasErrors()) {
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            model.addAttribute("problem", "Укажите адрес электронной почты и текущий пароль.");
            return render(user, model);
        }
        try {
            accounts.delete(user, body.email(), body.currentPassword());
        } catch (ApiException e) {
            response.setStatus(e.status().value());
            model.addAttribute("problem", e.getMessage());
            return render(user, model);
        }
        var session = request.getSession(false);
        if (session != null) session.invalidate();
        SecurityContextHolder.clearContext();
        return "redirect:/discover";
    }

    private String render(UUID user, Model model) {
        model.addAttribute("profile", profiles.get(user));
        model.addAttribute("options", profiles.settingsOptions(user));
        return "profile";
    }
}
