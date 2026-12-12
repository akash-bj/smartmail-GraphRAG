package com.example.ai_mail.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenAiCompatibleEmbeddingServiceTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicReference<JsonNode> payload = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private HttpServer server;
    private String response = "{\"data\":[{\"embedding\":[0.6,0.8]}]}";

    @BeforeEach
    void startProvider() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/embeddings", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            payload.set(mapper.readTree(exchange.getRequestBody()));
            byte[] body = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) { output.write(body); }
        });
        server.start();
    }

    @AfterEach
    void stopProvider() {
        server.stop(0);
    }

    private EmbeddingService service(String provider) {
        return new OpenAiCompatibleEmbeddingService(HttpClient.newHttpClient(), mapper,
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/", "unit-token", "model", 2, provider);
    }

    @Test
    void sendsNimPassageWithConfiguredModelAndDimensions() {
        assertThat(service("nvidia").embed("Some mail")).containsExactly(0.6, 0.8);
        assertThat(payload.get().path("input").get(0).asText()).isEqualTo("Some mail");
        assertThat(payload.get().get("input_type").asText()).isEqualTo("passage");
        assertThat(payload.get().get("model").asText()).isEqualTo("model");
        assertThat(payload.get().get("dimensions").asInt()).isEqualTo(2);
        assertThat(authorization.get()).isEqualTo("Bearer unit-token");
    }

    @Test
    void embedsMailboxQuestionsAsQueries() {
        assertThat(service("nvidia").embedQuery("What is due?")).containsExactly(0.6, 0.8);
        assertThat(payload.get().get("input_type").asText()).isEqualTo("query");
    }

    @Test
    void openAiUsesPortableFieldsAndRejectsMismatchedVectors() {
        response = "{\"data\":[{\"embedding\":[1]}]}";
        assertThatThrownBy(() -> service("openai").embed("Some mail")).hasMessageContaining("dimensions");
        assertThat(payload.get().has("input_type")).isFalse();
        assertThat(payload.get().has("truncate")).isFalse();
    }
}
