package com.finguard.forecast;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class ForecastInference {
    private static final Set<String> MODELS = Set.of("last_month", "mean_3", "damped_trend");
    private static final Set<String> METRICS = Set.of("last_month", "mean_3", "damped_trend", "selected");
    private static final int MAX_BYTES = 8192;
    private final RestClient client;
    private final ObjectMapper json;

    ForecastInference(@Value("${finguard.ml.url}") String url, @Value("${finguard.ml.token}") String token,
                      ObjectMapper json) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(3));
        client = RestClient.builder().baseUrl(url).requestFactory(factory)
            .defaultHeaders(headers -> headers.setBearerAuth(token)).build();
        this.json = json;
    }

    Optional<JsonNode> request(LocalDate cutoff, List<String> amounts, int horizon, int scale) {
        try {
            byte[] payload = json.writeValueAsBytes(Map.of("start", cutoff.minusMonths(amounts.size()).toString(),
                "amounts", amounts, "horizon", horizon, "scale", scale));
            return client.post().uri("/internal/v1/forecasts").contentType(MediaType.APPLICATION_JSON)
                .contentLength(payload.length).body(payload).exchange((request, response) -> {
                    if (!response.getStatusCode().is2xxSuccessful()) return Optional.empty();
                    byte[] bytes = response.getBody().readNBytes(MAX_BYTES + 1);
                    if (bytes.length > MAX_BYTES) return Optional.empty();
                    var result = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                        .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(bytes);
                    return valid(result, cutoff, amounts, horizon, scale) ? Optional.of(result) : Optional.empty();
                });
        } catch (IOException | RestClientException unavailable) {
            return Optional.empty();
        }
    }

    static boolean valid(JsonNode result, LocalDate cutoff, List<String> amounts, int horizon, int scale) {
        if (result == null || !result.isObject() || result.size() != 4
                || !"rolling-v1".equals(result.path("modelVersion").asText())) return false;
        var points = result.path("points");
        var evaluation = result.path("evaluation");
        if (!points.isArray() || !evaluation.isArray()) return false;
        boolean enough = amounts.size() >= 12 && amounts.stream().map(BigDecimal::new)
            .filter(value -> value.signum() > 0).limit(3).count() == 3;
        if (!enough) return "insufficient_data".equals(result.path("status").asText())
            && points.isEmpty() && evaluation.isEmpty();
        if (!"complete".equals(result.path("status").asText())
                || points.size() != horizon || evaluation.size() != horizon) return false;
        for (int index = 0; index < horizon; index++) {
            var point = points.get(index);
            var metrics = evaluation.get(index);
            if (!validPoint(point, cutoff.plusMonths(index), scale)
                    || !validMetrics(metrics, cutoff, amounts.size(), index + 1, scale)) return false;
        }
        return true;
    }

    private static boolean validPoint(JsonNode point, LocalDate month, int scale) {
        if (!point.isObject() || point.size() != 5 || !MODELS.contains(point.path("model").asText())
                || !month.toString().equals(point.path("month").asText())) return false;
        var lower = money(point.path("lower"), scale);
        var estimate = money(point.path("estimate"), scale);
        var upper = money(point.path("upper"), scale);
        return lower != null && estimate != null && upper != null
            && lower.compareTo(estimate) <= 0 && estimate.compareTo(upper) <= 0;
    }

    private static boolean validMetrics(JsonNode metrics, LocalDate cutoff, int months, int horizon, int scale) {
        int samples = months - 5 - 2 * horizon;
        var covered = metrics.path("covered");
        var mae = metrics.path("mae");
        if (!metrics.isObject() || metrics.size() != 6 || !integer(metrics.path("horizon"))
                || metrics.path("horizon").asLong() != horizon || !integer(metrics.path("samples"))
                || metrics.path("samples").asLong() != samples || !integer(covered)
                || covered.asLong() < 0 || covered.asLong() > samples || !mae.isObject() || mae.size() != 4) return false;
        if (samples == 0) {
            return metrics.path("firstMonth").isNull() && metrics.path("lastMonth").isNull()
                && METRICS.stream().allMatch(name -> mae.path(name).isNull());
        }
        return cutoff.minusMonths(samples).toString().equals(metrics.path("firstMonth").asText())
            && cutoff.minusMonths(1).toString().equals(metrics.path("lastMonth").asText())
            && METRICS.stream().allMatch(name -> money(mae.path(name), scale) != null);
    }

    private static boolean integer(JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToInt();
    }

    private static BigDecimal money(JsonNode value, int scale) {
        String fraction = scale == 0 ? "" : "\\.[0-9]{" + scale + "}";
        if (!value.isTextual() || !value.textValue().matches("(0|[1-9][0-9]{0,24})" + fraction)) return null;
        return new BigDecimal(value.textValue());
    }
}
