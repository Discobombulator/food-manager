package ru.foodmanager.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import ru.foodmanager.exception.ApiException;
import ru.foodmanager.security.AutentigoJwtVerifier;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Component
public class AutentigoClient {
    private final RestClient client;
    private final boolean enabled;
    private final AutentigoJwtVerifier verifier;

    AutentigoClient(@Value("${auth.autentigo-url:}") String url, AutentigoJwtVerifier verifier) {
        enabled = !url.isBlank();
        this.verifier = verifier;
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(15));
        client = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    public UUID register(String email, String password) {
        if (!enabled) throw unavailable();
        try {
            var response = client.post().uri("/v1/users").body(Map.of("email", email, "password", password))
                    .retrieve().body(Map.class);
            if (response == null || !email.equals(response.get("email")) || !(response.get("id") instanceof String id)) {
                throw unavailable();
            }
            return UUID.fromString(id);
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 409) {
                throw new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN", "Этот адрес электронной почты уже используется");
            }
            if (e.getStatusCode().value() == 400) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_CREDENTIALS", "Проверьте адрес электронной почты и пароль");
            }
            throw unavailable();
        } catch (RestClientException | IllegalArgumentException e) {
            throw unavailable();
        }
    }

    public VerifiedCredentials verify(String email, String password) {
        if (!enabled) throw unavailable();
        try {
            var response = client.post().uri("/v1/sessions")
                    .body(Map.of("basic", Map.of("email", email, "password", password)))
                    .retrieve().body(Map.class);
            if (response == null || !(response.get("access_token") instanceof String token)) {
                throw unavailable();
            }
            var claims = verifier.verify(token);
            return new VerifiedCredentials(claims.subject(), token, claims.expiresAt());
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 401) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Неверный адрес электронной почты или пароль");
            }
            throw unavailable();
        } catch (RestClientException | IllegalArgumentException e) {
            throw unavailable();
        }
    }

    public record VerifiedCredentials(UUID userId, String accessToken, Instant expiresAt) {}

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_UNAVAILABLE", "Сервис входа временно недоступен");
    }
}
