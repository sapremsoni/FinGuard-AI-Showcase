package com.finguard.assistant;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import static com.finguard.assistant.AssistantModels.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class AssistantInterpretationTest {
    private static final String PATH = "/internal/v1/assistant/explain";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Answer VERIFIED = new Answer(Intent.SPENDING, Status.ANSWERED, "Verified",
        new Source("Financial ledger analytics", Ledger.FINANCIAL, "INR", LocalDate.parse("2024-03-01"),
            LocalDate.parse("2024-04-01"), LocalDate.parse("2024-01-30"), null),
        List.of(new Fact("Total spending", "44.50"), new Fact("Previous spending", "16.00")), null);

    @Test
    void disabledAndInvalidResponsesKeepTheExactAnswer() throws IOException {
        var payload = new AtomicReference<String>();
        var response = new AtomicReference<>("{\"trend\":\"higher\"}");
        var server = server();
        server.createContext(PATH, exchange -> {
            try (exchange) {
                payload.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                var bytes = response.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            assertThat(client(server, false).interpret(VERIFIED)).isSameAs(VERIFIED);
            assertThat(payload).hasValue(null);
            var enabled = client(server, true);
            assertThat(enabled.interpret(VERIFIED)).isEqualTo(
                VERIFIED.interpreted("Spending was higher compared with the preceding period."));
            assertThat(JSON.readTree(payload.get())).isEqualTo(JSON.readTree("{\"current\":\"44.50\",\"previous\":\"16.00\"}"));
            for (String invalid : List.of("{\"trend\":\"lower\"}", "{\"trend\":\"higher\",\"claim\":1}", "{} {}")) {
                response.set(invalid);
                assertThat(enabled.interpret(VERIFIED)).isSameAs(VERIFIED);
            }
        } finally {
            server.stop(0);
        }
    }

    @Test
    void stalledBodyKeepsTheExactAnswerWithinTheDeadline() throws IOException {
        var server = server();
        var release = new CountDownLatch(1);
        var reached = new CountDownLatch(1);
        server.createContext(PATH, exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().write('{');
                exchange.getResponseBody().flush();
                reached.countDown();
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException interruption) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        try {
            var enabled = client(server, true);
            assertTimeoutPreemptively(Duration.ofSeconds(3),
                () -> assertThat(enabled.interpret(VERIFIED)).isSameAs(VERIFIED));
            assertThat(reached.getCount()).isZero();
        } finally {
            release.countDown();
            server.stop(0);
        }
    }

    private static HttpServer server() throws IOException {
        return HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    }

    private static AssistantInterpretation client(HttpServer server, boolean enabled) {
        return new AssistantInterpretation("http://127.0.0.1:" + server.getAddress().getPort(),
            "test-service-token", enabled, JSON);
    }
}
