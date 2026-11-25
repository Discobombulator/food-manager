package ru.foodmanager.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import ru.foodmanager.exception.ApiErrors;

@Configuration
public class SecurityConfiguration {
    static boolean internalReadinessRequest(HttpServletRequest request) {
        String address = request.getRemoteAddr();
        return "GET".equals(request.getMethod()) && "/internal/ready".equals(request.getRequestURI())
                && ("127.0.0.1".equals(address) || "::1".equals(address) || "0:0:0:0:0:0:0:1".equals(address));
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    CsrfTokenRepository csrfTokenRepository() {
        return new HttpSessionCsrfTokenRepository();
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, ObjectMapper json, SecurityContextRepository context,
                                 CsrfTokenRepository csrf, @Value("${health.internal.probes:false}") boolean internalProbes,
                                 @Value("${server.servlet.session.cookie.name:SESSION}") String cookieName) throws Exception {
        return http
                .authorizeHttpRequests(a -> a
                        .requestMatchers(request -> internalProbes && internalReadinessRequest(request)).permitAll()
                        .requestMatchers("/internal/**").denyAll()
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/auth/status", "/api/v1/guest/dishes/*", "/api/v1/discovery/dishes/*").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/discovery/feed").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/login", "/register", "/discover", "/profile", "/onboarding",
                                "/settings", "/favorites", "/history", "/plans", "/plans/*", "/plans/*/shopping",
                                "/plans/*/items/*/alternatives", "/plans/*/items/*/recipe",
                                "/shopping", "/dishes/*", "/page-assets/**").permitAll()
                        .requestMatchers("/api/v1/auth/csrf", "/api/v1/auth/register", "/api/v1/auth/login",
                                "/actuator/health/liveness", "/", "/images/**", "/favicon.ico").permitAll()
                        .requestMatchers("/admin/**", "/api/v1/admin/**", "/actuator/**").hasRole("OPERATOR")
                        .anyRequest().authenticated())
                .securityContext(c -> c.securityContextRepository(context).requireExplicitSave(true))
                .requestCache(cache -> cache.disable())
                .csrf(c -> c.csrfTokenRepository(csrf).requireCsrfProtectionMatcher(req -> {
                    if (!org.springframework.security.web.csrf.CsrfFilter.DEFAULT_CSRF_MATCHER.matches(req)) return false;
                    String path = req.getServletPath();
                    if (req.getMethod().equals("POST") && path.equals("/api/v1/discovery/feed")) return false;
                    if (path.equals("/api/v1/auth/login") || path.equals("/api/v1/auth/register")) return true;
                    if (!path.startsWith("/api/v1/") || path.equals("/api/v1/auth/logout")) return true;
                    return org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication() != null;
                }))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> ApiErrors.write(json, res, 401, "AUTH_REQUIRED", "Войдите в аккаунт"))
                        .accessDeniedHandler((req, res, ex) -> ApiErrors.write(json, res, 403,
                                ex instanceof CsrfException ? "CSRF_INVALID" : "ACCESS_DENIED", "Действие запрещено")))
                .logout(l -> l.logoutUrl("/api/v1/auth/logout").invalidateHttpSession(true).clearAuthentication(true)
                        .deleteCookies(cookieName).logoutSuccessHandler((req, res, auth) -> res.setStatus(204)))
                .build();
    }
}
