package com.github.ashez2000.bookstore.orders.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/** Gets a service token from auth (client credentials) and reuses it until shortly before it expires. */
@Component
public class ServiceTokenProvider {

    private static final Duration REFRESH_MARGIN = Duration.ofSeconds(30);

    private final RestClient authClient;
    private final String clientId;
    private final String clientSecret;

    private String token;
    private Instant expiresAt = Instant.EPOCH;

    public ServiceTokenProvider(RestClient.Builder builder,
                                @Value("${auth.url}") String authUrl,
                                @Value("${app.service-client.id}") String clientId,
                                @Value("${app.service-client.secret}") String clientSecret,
                                @Value("${http.connect-timeout}") Duration connectTimeout,
                                @Value("${http.read-timeout}") Duration readTimeout) {
        this.authClient = HttpClientConfig.restClient(builder, authUrl, connectTimeout, readTimeout);
        this.clientId = clientId;
        this.clientSecret = clientSecret;
    }

    public synchronized String getToken() {
        if (token == null || Instant.now().isAfter(expiresAt.minus(REFRESH_MARGIN))) {
            fetch();
        }
        return token;
    }

    private void fetch() {
        try {
            var response = authClient.post()
                    .uri("/api/auth/service-token")
                    .body(Map.of("clientId", clientId, "clientSecret", clientSecret))
                    .retrieve()
                    .body(TokenResponse.class);
            if (response == null || response.accessToken() == null) {
                throw new IllegalStateException("Empty token response");
            }
            token = response.accessToken();
            expiresAt = Instant.now().plusSeconds(response.expiresIn());
        } catch (RestClientException | IllegalStateException e) {
            // The saga treats ResourceAccessException as "service unavailable".
            throw new ResourceAccessException("Cannot get service token: " + e.getMessage());
        }
    }

    record TokenResponse(String accessToken, long expiresIn) {
    }
}
