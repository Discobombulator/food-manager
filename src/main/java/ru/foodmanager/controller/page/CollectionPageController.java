package ru.foodmanager.controller.page;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.service.ReactionService;
import ru.foodmanager.service.discovery.DiscoveryService;

import java.security.Principal;
import java.util.UUID;

@Controller
public class CollectionPageController {
    private final DiscoveryService discovery;
    private final ReactionService reactions;

    public CollectionPageController(DiscoveryService discovery, ReactionService reactions) {
        this.discovery = discovery;
        this.reactions = reactions;
    }

    @GetMapping("/favorites")
    String favorites(Principal principal, HttpServletResponse response, Model model,
                     @RequestParam(required = false) String cursor) {
        if (principal == null) return denied(response);
        return collection(principal, response, model, cursor, null, "favorites");
    }

    @GetMapping("/history")
    String history(Principal principal, HttpServletResponse response, Model model,
                   @RequestParam(required = false) String cursor, @RequestParam(required = false) String reaction) {
        if (principal == null) return denied(response);
        return collection(principal, response, model, cursor, reaction, "history");
    }

    private String collection(Principal principal, HttpServletResponse response, Model model,
                              String cursor, String reaction, String mode) {
        model.addAttribute("mode", mode);
        model.addAttribute("reaction", reaction);
        try {
            model.addAttribute("page", discovery.list(user(principal), mode, reaction, cursor, 20));
        } catch (ApiException e) {
            if (!"FEED_CHANGED".equals(e.code())) throw e;
            response.setStatus(HttpServletResponse.SC_CONFLICT);
            model.addAttribute("stale", true);
        }
        return "discovery/collection";
    }

    @GetMapping("/dishes/{id}")
    String recipe(Principal principal, HttpServletResponse response, Model model, @PathVariable UUID id) {
        if (principal == null) return denied(response);
        model.addAttribute("dish", discovery.detail(user(principal), id));
        return "discovery/recipe";
    }

    @PostMapping("/favorites/{id}/remove")
    String removeFavorite(Principal principal, @PathVariable UUID id) {
        reactions.react(user(principal), id, null, false);
        return "redirect:/favorites";
    }

    @PostMapping("/history/{id}/undo")
    String undo(Principal principal, @PathVariable UUID id) {
        reactions.react(user(principal), id, null, null);
        return "redirect:/history";
    }

    private static UUID user(Principal principal) {
        return UUID.fromString(principal.getName());
    }

    private static String denied(HttpServletResponse response) {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        return "access-denied";
    }
}
