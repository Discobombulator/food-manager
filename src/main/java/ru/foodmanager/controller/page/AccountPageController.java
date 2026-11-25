package ru.foodmanager.controller.page;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.security.Principal;

@Controller
public class AccountPageController {
    @GetMapping("/login")
    String login(Principal principal, Model model) {
        if (principal != null) return "redirect:/discover";
        model.addAttribute("registration", false);
        return "authorization";
    }

    @GetMapping("/register")
    String register(Principal principal, Model model) {
        if (principal != null) return "redirect:/discover";
        model.addAttribute("registration", true);
        return "authorization";
    }

    @GetMapping("/shopping")
    String shopping(HttpServletResponse response, Principal principal) {
        if (principal == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return "access-denied";
        }
        return "redirect:/plans";
    }
}
