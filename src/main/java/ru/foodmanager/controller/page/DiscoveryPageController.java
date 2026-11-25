package ru.foodmanager.controller.page;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import ru.foodmanager.service.CatalogLookupService;
import ru.foodmanager.service.ProfileService;

import java.security.Principal;
import java.util.UUID;

@Controller
public class DiscoveryPageController {
    private final boolean guestDiscoveryEnabled;
    private final ProfileService profiles;
    private final CatalogLookupService catalog;

    public DiscoveryPageController(@Value("${discovery.guest-discovery-enabled:true}") boolean guestDiscoveryEnabled,
                                   ProfileService profiles, CatalogLookupService catalog) {
        this.guestDiscoveryEnabled = guestDiscoveryEnabled;
        this.profiles = profiles;
        this.catalog = catalog;
    }

    @GetMapping({"/", "/discover"})
    String discover(Principal principal, Model model) {
        if (principal != null && !profiles.get(UUID.fromString(principal.getName())).onboardingCompleted())
            return "redirect:/onboarding";
        model.addAttribute("account", principal != null);
        model.addAttribute("operator", principal instanceof Authentication authentication
                && authentication.getAuthorities().stream().anyMatch(role -> role.getAuthority().equals("ROLE_OPERATOR")));
        model.addAttribute("catalog", catalog.summary());
        if (principal != null) return "discovery/feed";
        return guestDiscoveryEnabled ? "discovery/feed" : "redirect:/login";
    }
}

