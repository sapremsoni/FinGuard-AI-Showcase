package com.finguard.health;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class MlHealthClient {
    private final RestClient client;

    MlHealthClient(@Value("${finguard.ml.url}") String url,
                   @Value("${finguard.ml.token}") String token) {
        if (token.length() < 32) {
            throw new IllegalArgumentException("ML_INTERNAL_TOKEN must contain at least 32 characters");
        }
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build();
        var requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(Duration.ofMillis(900));
        client = RestClient.builder()
            .baseUrl(url)
            .requestFactory(requests)
            .defaultHeaders(headers -> headers.setBearerAuth(token))
            .build();
    }

    boolean isAvailable(String correlationId) {
        try {
            var response = client.get().uri("/internal/v1/health")
                .header("X-Correlation-ID", correlationId)
                .retrieve().body(MlStatus.class);
            return response != null && "ready".equals(response.status());
        } catch (RestClientException unavailable) {
            return false;
        }
    }

    private record MlStatus(String status) {}
}
