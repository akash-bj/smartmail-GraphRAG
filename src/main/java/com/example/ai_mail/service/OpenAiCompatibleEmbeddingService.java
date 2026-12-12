package com.example.ai_mail.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@Service
@ConditionalOnProperty(name = "app.neo4j.enabled", havingValue = "true")
public class OpenAiCompatibleEmbeddingService implements EmbeddingService {
    private final ModelHttpClient http;
    private final ObjectMapper mapper;
    private final URI endpoint;
    private final String apiKey;
    private final String model;
    private final int dimensions;
    private final boolean nvidia;

    public OpenAiCompatibleEmbeddingService(HttpClient http, ObjectMapper mapper, String baseUrl, String apiKey,
                                           String model, int dimensions, String provider) {
        this(new ModelHttpClient(http, 0), mapper, baseUrl, apiKey, model, dimensions, provider);
    }

    @Autowired
    OpenAiCompatibleEmbeddingService(ModelHttpClient http, ObjectMapper mapper,
            @Value("${app.embedding.base-url}") String baseUrl, @Value("${app.embedding.api-key}") String apiKey,
            @Value("${app.embedding.model}") String model, @Value("${app.embedding.dimensions}") int dimensions,
            @Value("${app.embedding.provider}") String provider) {
        this.http = http;
        this.mapper = mapper;
        this.endpoint = URI.create(baseUrl.replaceAll("/+$", "") + "/embeddings");
        this.apiKey = apiKey;
        this.model = model;
        this.dimensions = dimensions;
        this.nvidia = switch (provider) {
            case "nvidia" -> true;
            case "openai" -> false;
            default -> throw new IllegalArgumentException("Embedding provider must be nvidia or openai.");
        };
    }

    @Override
    public List<Double> embed(String text) {
        return embed(text, false);
    }

    @Override
    public List<Double> embedQuery(String question) {
        return embed(question, true);
    }

    private List<Double> embed(String text, boolean query) {
        if (apiKey.isBlank()) {
            throw new IllegalStateException("An embedding API key is required.");
        }
        var payload = mapper.createObjectNode().put("model", model)
                .put("dimensions", dimensions).put("encoding_format", "float");
        payload.putArray("input").add(text);
        if (nvidia) {
            payload.put("input_type", query ? "query" : "passage").put("truncate", "END");
        }
        var request = HttpRequest.newBuilder(endpoint)
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .timeout(Duration.ofSeconds(45))
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString())).build();
        try {
            var response = http.send(request, !query);
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Embedding provider returned HTTP " + response.statusCode());
            }
            var responseJson = mapper.readTree(response.body());
            var vector = responseJson.path("data").path(0).path("embedding");
            if (!vector.isArray() || vector.size() != dimensions) {
                throw new IllegalStateException("Embedding response does not match configured dimensions.");
            }
            List<Double> result = new ArrayList<>(dimensions);
            boolean nonzero = false;
            for (JsonNode element : vector) {
                double value = element.doubleValue();
                if (!element.isNumber() || !Float.isFinite((float) value)) {
                    throw new IllegalStateException("Embedding contains an invalid coordinate.");
                }
                nonzero |= (float) value != 0;
                result.add(value);
            }
            if (!nonzero) {
                throw new IllegalStateException("A zero embedding cannot be indexed with cosine similarity.");
            }
            return result;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Embedding request was interrupted.", exception);
        } catch (IOException exception) {
            throw new IllegalStateException("Embedding request failed.", exception);
        }
    }
}
