package ru.foodmanager.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component
public final class AutentigoTokenCookie {
    @Value("${auth.cookie-secure:false}")
    private boolean secure;

    public void write(HttpServletResponse response, String token, Instant expiresAt) {
        Duration maxAge = Duration.between(Instant.now(), expiresAt);
        response.addHeader("Set-Cookie", ResponseCookie.from(AutentigoTokenAuthenticationFilter.COOKIE_NAME, token)
                .httpOnly(true).secure(secure).sameSite("Lax").path("/").maxAge(maxAge).build().toString());
    }

    public void clear(HttpServletResponse response) {
        response.addHeader("Set-Cookie", ResponseCookie.from(AutentigoTokenAuthenticationFilter.COOKIE_NAME, "")
                .httpOnly(true).secure(secure).sameSite("Lax").path("/").maxAge(Duration.ZERO).build().toString());
    }
}
