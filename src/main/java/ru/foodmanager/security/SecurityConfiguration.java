package ru.foodmanager.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.session.SessionManagementFilter;
import ru.foodmanager.exception.ApiErrors;

@Configuration
public class SecurityConfiguration {
    static boolean internalReadinessRequest(HttpServletRequest request) {
        String address = request.getRemoteAddr();
        return "GET".equals(request.getMethod()) && "/internal/ready".equals(request.getRequestURI())
                && ("127.0.0.1".equals(address) || "::1".equals(address) || "0:0:0:0:0:0:0:1".equals(address));
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new NullSecurityContextRepository();
    }

    @Bean
    CsrfTokenRepository csrfTokenRepository(@Value("${auth.cookie-secure:false}") boolean secure) {
        var repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieCustomizer(cookie -> cookie.path("/").sameSite("Lax").secure(secure));
        return repository;
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, ObjectMapper json, SecurityContextRepository context,
                                 CsrfTokenRepository csrf, @Value("${health.internal.probes:false}") boolean internalProbes,
                                 AutentigoJwtVerifier jwtVerifier,
                                 RajtigoOperatorAuthorization operatorAuthorization) throws Exception {
        return http
                .authorizeHttpRequests(a -> a
                        .requestMatchers(request -> internalProbes && internalReadinessRequest(request)).permitAll()
                        .requestMatchers("/internal/**").denyAll()
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/api/v1/auth/status", "/api/v1/guest/dishes/*", "/api/v1/discovery/dishes/*").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/v1/discovery/feed").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/login", "/register", "/discover", "/profile", "/onboarding",
                                "/settings", "/favorites", "/history", "/plans", "/plans/*", "/plans/*/shopping", "/plans/*/diary",
                                "/plans/*/items/*/alternatives", "/plans/*/items/*/recipe",
                                "/shopping", "/dishes/*", "/page-assets/**").permitAll()
                        .requestMatchers("/api/v1/auth/csrf", "/api/v1/auth/register", "/api/v1/auth/login",
                                "/actuator/health/liveness", "/", "/images/**", "/favicon.ico").permitAll()
                        .requestMatchers("/admin/**", "/api/v1/admin/**").access(operatorAuthorization)
                        .requestMatchers("/actuator/**").access(operatorAuthorization)
                        .anyRequest().authenticated())
                .securityContext(c -> c.securityContextRepository(context).requireExplicitSave(true))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterAfter(new AutentigoTokenAuthenticationFilter(jwtVerifier), SessionManagementFilter.class)
                .requestCache(cache -> cache.disable())
                .csrf(c -> c.csrfTokenRepository(csrf).requireCsrfProtectionMatcher(req -> {
                    if (!org.springframework.security.web.csrf.CsrfFilter.DEFAULT_CSRF_MATCHER.matches(req)) return false;
                    return !req.getMethod().equals("POST") || !req.getServletPath().equals("/api/v1/discovery/feed");
                }))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> ApiErrors.write(json, res, 401, "AUTH_REQUIRED", "Войдите в аккаунт"))
                        .accessDeniedHandler((req, res, ex) -> ApiErrors.write(json, res, 403,
                                ex instanceof CsrfException ? "CSRF_INVALID" : "ACCESS_DENIED", "Действие запрещено")))
                .logout(l -> l.logoutUrl("/api/v1/auth/logout").clearAuthentication(true)
                        .deleteCookies(AutentigoTokenAuthenticationFilter.COOKIE_NAME)
                        .logoutSuccessHandler((req, res, auth) -> res.setStatus(204)))
                .build();
    }
}
