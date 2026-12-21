package com.finguard.assistant;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import static com.finguard.assistant.AssistantModels.*;

@Component
class AssistantInterpretation {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(400)).build();
    private final boolean enabled;
    private final URI endpoint;
    private final String token;
    private final ObjectMapper json;

    AssistantInterpretation(@Value("${finguard.ml.url}") String url, @Value("${finguard.ml.token}") String token,
                            @Value("${ASSISTANT_OLLAMA_ENABLED:false}") boolean enabled, ObjectMapper json) {
        endpoint = URI.create(url + "/internal/v1/assistant/explain");
        this.token = token;
        this.enabled = enabled;
        this.json = json;
    }

    Answer interpret(Answer answer) {
        if (!enabled || answer.intent() != Intent.SPENDING || answer.status() != Status.ANSWERED) return answer;
        String current = answer.facts().get(0).value();
        String previous = answer.facts().get(1).value();
        int comparison = new BigDecimal(current).compareTo(new BigDecimal(previous));
        String expected = comparison > 0 ? "higher" : comparison < 0 ? "lower" : "unchanged";
        try {
            var request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(2))
                .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of(
                    "current", current, "previous", previous)))).build();
            var pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
            HttpResponse<byte[]> response;
            try {
                response = pending.get(2, TimeUnit.SECONDS);
            } catch (TimeoutException | InterruptedException timeout) {
                pending.cancel(true);
                throw timeout;
            }
            if (response.statusCode() != 200 || response.body().length > 128) return answer;
            var body = json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY).readTree(response.body());
            if (body == null || !body.isObject() || body.size() != 1 || !expected.equals(body.path("trend").asText())) {
                return answer;
            }
            return answer.interpreted("Spending was " + expected + " compared with the preceding period.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return answer;
        } catch (IOException | TimeoutException | ExecutionException unavailable) {
            return answer;
        }
    }
}
