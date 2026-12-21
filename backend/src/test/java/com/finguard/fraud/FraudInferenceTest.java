package com.finguard.fraud;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FraudInferenceTest {
    private final FraudInference client = new FraudInference("http://127.0.0.1", "test-inference-token",
        new ObjectMapper());
    private static final String RESPONSE = """
        {"contractVersion":"1","modelVersion":"test-v1","score":0.25,"supervisedFlag":false,"isolationFlag":true}
        """;

    @Test
    void validatesModelResponseTypesAndBounds() throws Exception {
        var model = client.decode(bytes(RESPONSE)).orElseThrow();
        assertEquals(0.25, model.score());
        assertFalse(model.supervisedFlag());
        assertTrue(model.isolationFlag());
        assertTrue(client.decode(bytes(RESPONSE.replace("0.25", "1.01"))).isEmpty());
        assertTrue(client.decode(bytes(RESPONSE.replace("0.25", "\"0.25\""))).isEmpty());
        assertTrue(client.decode(bytes(RESPONSE.replace("true", "null"))).isEmpty());
        assertTrue(client.decode(bytes(RESPONSE.replace("\"1\"", "1"))).isEmpty());
        assertTrue(client.decode(bytes(RESPONSE.replace("test-v1", ""))).isEmpty());
        assertThrows(IOException.class, () -> client.decode(bytes(RESPONSE + "{}")));
    }

    @Test
    void acceptsOnlyVersionMatchedAttributionWithAdditivity() throws Exception {
        String features = """
            [{"feature":"amount_inr","value":0.125},{"feature":"amount_vs_prior_mean","value":-0.125},
             {"feature":"history_count","value":0}]
            """;
        String response = """
            {"modelVersion":"test-v1","explanationVersion":"exact-shap-v1","components":[
            {"kind":"SUPERVISED","baseValue":0.25,"output":0.25,"contributions":%s},
            {"kind":"ISOLATION","baseValue":0.5,"output":0.5,"contributions":%s}]}
            """.formatted(features, features);
        var reference = client.decode(bytes(RESPONSE)).orElseThrow();
        var explanation = client.decodeAttribution(bytes(response), reference).orElseThrow();
        assertEquals(-0.125, explanation.components().getFirst().contributions().get(1).value());
        assertTrue(client.decodeAttribution(bytes(response.replace("test-v1", "wrong")), reference).isEmpty());
        assertTrue(client.decodeAttribution(bytes(response.replace("-0.125", "0.125")), reference).isEmpty());
        assertTrue(client.decodeAttribution(bytes(response.replace("0.25", "0.3")), reference).isEmpty());
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
