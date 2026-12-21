package com.finguard.fraud;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class FraudInference {
    private final RestClient client;
    private final ObjectMapper json;

    FraudInference(@Value("${finguard.ml.url}") String url, @Value("${finguard.ml.token}") String token,
                   ObjectMapper json) {
        var transport = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(500)).build();
        var factory = new JdkClientHttpRequestFactory(transport);
        factory.setReadTimeout(Duration.ofSeconds(1));
        client = RestClient.builder().baseUrl(url).requestFactory(factory)
            .defaultHeaders(headers -> headers.setBearerAuth(token)).build();
        this.json = json;
    }

    Optional<Model> score(double amount, double ratio, long history) {
        return request("/internal/v1/fraud/score", amount, ratio, history, 4096, this::decode);
    }

    Optional<Attribution> explain(double amount, double ratio, long history, Model reference) {
        return request("/internal/v1/fraud/explain", amount, ratio, history, 8192,
            body -> decodeAttribution(body, reference));
    }

    private <T> Optional<T> request(String path, double amount, double ratio, long history, int maximumBytes,
                                    Decoder<T> decoder) {
        try {
            byte[] payload = json.writeValueAsBytes(Map.of(
                "amount_inr", amount, "amount_vs_prior_mean", ratio, "history_count", history));
            return client.post().uri(path).contentType(MediaType.APPLICATION_JSON)
                .contentLength(payload.length).body(payload)
                .exchange((request, response) -> {
                    if (!response.getStatusCode().is2xxSuccessful()) return Optional.empty();
                    byte[] body = response.getBody().readNBytes(maximumBytes + 1);
                    return body.length <= maximumBytes ? decoder.decode(body) : Optional.empty();
                });
        } catch (IOException | RestClientException unavailable) {
            return Optional.empty();
        }
    }

    private JsonNode parse(byte[] body) throws IOException {
        return json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(body);
    }

    Optional<Model> decode(byte[] body) throws IOException {
        JsonNode result = parse(body);
        if (result == null || !result.isObject() || result.size() != 5
                || !result.path("contractVersion").isTextual() || !"1".equals(result.path("contractVersion").textValue())
                || !result.path("modelVersion").isTextual() || !result.path("modelVersion").textValue().matches("[A-Za-z0-9._-]{1,100}")
                || !result.path("score").isNumber() || !result.path("supervisedFlag").isBoolean()
                || !result.path("isolationFlag").isBoolean()) return Optional.empty();
        double score = result.path("score").doubleValue();
        if (!Double.isFinite(score) || score < 0 || score > 1) return Optional.empty();
        return Optional.of(new Model(score, result.path("modelVersion").textValue(),
            result.path("supervisedFlag").booleanValue(), result.path("isolationFlag").booleanValue()));
    }

    Optional<Attribution> decodeAttribution(byte[] body, Model reference) throws IOException {
        JsonNode response = parse(body);
        if (response == null || !response.isObject() || response.size() != 3
                || !reference.modelVersion().equals(response.path("modelVersion").textValue())
                || !"exact-shap-v1".equals(response.path("explanationVersion").textValue())) return Optional.empty();
        var components = response.path("components");
        if (!components.isArray() || components.size() != 2) return Optional.empty();
        var supervised = component(components.get(0), "SUPERVISED");
        var isolation = component(components.get(1), "ISOLATION");
        if (supervised.isEmpty() || isolation.isEmpty()
                || Math.abs(supervised.get().output() - reference.score()) > 1e-9) return Optional.empty();
        return Optional.of(new Attribution(reference.modelVersion(), "exact-shap-v1",
            List.of(supervised.get(), isolation.get())));
    }

    private Optional<Component> component(JsonNode node, String kind) {
        double base = number(node.path("baseValue"));
        double output = number(node.path("output"));
        var values = node.path("contributions");
        if (!node.isObject() || node.size() != 4 || !kind.equals(node.path("kind").textValue())
                || !(base >= 0 && base <= 1 && output >= 0 && output <= 1)
                || !values.isArray() || values.size() != 3) return Optional.empty();
        var contributions = new java.util.ArrayList<Contribution>();
        var features = List.of("amount_inr", "amount_vs_prior_mean", "history_count");
        for (int i = 0; i < features.size(); i++) {
            var entry = values.get(i);
            double impact = number(entry.path("value"));
            if (!entry.isObject() || entry.size() != 2 || !features.get(i).equals(entry.path("feature").textValue())
                    || !(impact >= -1 && impact <= 1)) return Optional.empty();
            contributions.add(new Contribution(features.get(i), impact));
        }
        if (Math.abs(base + contributions.stream().mapToDouble(Contribution::value).sum() - output) > 1e-9) {
            return Optional.empty();
        }
        return Optional.of(new Component(kind, base, output, List.copyOf(contributions)));
    }

    private static double number(JsonNode node) {
        return node.isNumber() ? node.doubleValue() : Double.NaN;
    }

    @FunctionalInterface
    private interface Decoder<T> { Optional<T> decode(byte[] body) throws IOException; }

    record Attribution(String modelVersion, String explanationVersion, List<Component> components) {}
    record Component(String kind, double baseValue, double output, List<Contribution> contributions) {}
    record Contribution(String feature, double value) {}

    record Model(double score, String modelVersion, boolean supervisedFlag, boolean isolationFlag) {}
}
