package ru.foodmanager.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

/** Calls Rajtigo with the current user's Autentigo access token. */
@Component
public final class RajtigoClient {
    private static final Logger log = LoggerFactory.getLogger(RajtigoClient.class);
    private final RestClient client;
    private final boolean enabled;

    RajtigoClient(@Value("${auth.rajtigo-url:}") String url) {
        enabled = !url.isBlank();
        var factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().baseUrl(url).requestFactory(factory).build();
    }

    public boolean hasPermission(String user, String permission, String accessToken) {
        if (!enabled || accessToken == null || accessToken.isBlank()) return false;
        try {
            var response = client.post()
                    .uri("/v1/users/{user}:checkPermission", user)
                    .headers(headers -> headers.setBearerAuth(accessToken))
                    .body(new PermissionCheck(permission, null))
                    .retrieve()
                    .body(Map.class);
            return response != null && Boolean.TRUE.equals(response.get("granted"));
        } catch (RestClientException e) {
            log.warn("Rajtigo permission check failed closed for user {}: {}", user, e.getMessage());
            return false;
        }
    }

    private record PermissionCheck(String permission, Object resource) {}
}
