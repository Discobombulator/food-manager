package ru.foodmanager.controller.page;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import ru.foodmanager.service.CatalogLookupService;
import ru.foodmanager.service.ProfileService;
import ru.foodmanager.security.RajtigoOperatorAuthorization;

import java.security.Principal;
import java.util.UUID;

@Controller
public class DiscoveryPageController {
    private final boolean guestDiscoveryEnabled;
    private final ProfileService profiles;
    private final CatalogLookupService catalog;
    private final RajtigoOperatorAuthorization operatorAuthorization;

    public DiscoveryPageController(@Value("${discovery.guest-discovery-enabled:true}") boolean guestDiscoveryEnabled,
                                   ProfileService profiles, CatalogLookupService catalog,
                                   RajtigoOperatorAuthorization operatorAuthorization) {
        this.guestDiscoveryEnabled = guestDiscoveryEnabled;
        this.profiles = profiles;
        this.catalog = catalog;
        this.operatorAuthorization = operatorAuthorization;
    }

    @GetMapping({"/", "/discover"})
    String discover(Principal principal, Model model) {
        if (principal != null && !profiles.get(UUID.fromString(principal.getName())).onboardingCompleted())
            return "redirect:/onboarding";
        model.addAttribute("account", principal != null);
        model.addAttribute("operator", operatorAuthorization.isOperator(
                principal instanceof org.springframework.security.core.Authentication authentication
                        ? authentication : null));
        model.addAttribute("catalog", catalog.summary());
        if (principal != null) return "discovery/feed";
        return guestDiscoveryEnabled ? "discovery/feed" : "redirect:/login";
    }
}

