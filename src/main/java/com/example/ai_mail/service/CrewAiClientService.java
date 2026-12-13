package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.GeneratedReply;
import com.example.ai_mail.model.GraphContextBundle;
import com.example.ai_mail.model.ReplyEmail;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@Service
public class CrewAiClientService {
    public enum Mode {
        GRAPHRAG, FLATRAG
    }

    private static final Logger log = LoggerFactory.getLogger(CrewAiClientService.class);
    private final GraphRagRetrievalService graph;
    private final FlatRagRetrievalService flat;
    private final ReplyGenerationService nativeReplies;
    private final ObjectMapper mapper;
    private final URI base;
    private final boolean enabled;
    private final Duration healthTimeout;
    private final Duration replyTimeout;
    private final HttpClient http;

    public CrewAiClientService(GraphRagRetrievalService graph, FlatRagRetrievalService flat,
                               ReplyGenerationService nativeReplies, ObjectMapper mapper,
                               @Value("${app.crewai.url:http://localhost:8001}") String url,
                               @Value("${app.crewai.enabled:true}") boolean enabled,
                               @Value("${app.crewai.connect-timeout-ms:1500}") int connectTimeoutMs,
                               @Value("${app.crewai.read-timeout-ms:60000}") int readTimeoutMs) {
        this.graph = graph;
        this.flat = flat;
        this.nativeReplies = nativeReplies;
        this.mapper = mapper;
        this.base = URI.create(url.endsWith("/") ? url : url + "/");
        this.enabled = enabled;
        this.healthTimeout = Duration.ofMillis(connectTimeoutMs);
        this.replyTimeout = Duration.ofMillis(readTimeoutMs);
        this.http = HttpClient.newBuilder().connectTimeout(healthTimeout).build();
    }

    public GeneratedReply generate(Email source, Mode mode, boolean useCrewAi) {
        ReplyEmail email = ReplyEmail.from(source);
        if (email.muteReason() != null) return GeneratedReply.muted(email.muteReason(), email.messageId());
        GraphContextBundle context = mode == Mode.GRAPHRAG ? graph.retrieve(source) : flat.retrieve(source);
        if (enabled && useCrewAi) {
            try {
                return requestReply(email, mode, context);
            } catch (IOException ex) {
                // Parsing exceptions may include excerpts of the mail. Log only the failure type.
                log.warn("CrewAI unavailable for email {} ({}). Using the Java reply engine.",
                        source.getId(), ex.getClass().getSimpleName());
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("The reply request was interrupted.", ex);
            }
        }
        try {
            return nativeReplies.generate(email, context);
        } catch (ReplyGenerationService.RefinementFailedException failure) {
            log.warn("Returning first draft for email {} after refinement failed ({}).",
                    source.getId(), failure.getCause().getClass().getSimpleName());
            return GeneratedReply.forReview(failure.draft, email.messageId());
        }
    }

    private GeneratedReply requestReply(ReplyEmail email, Mode mode, GraphContextBundle context)
            throws IOException, InterruptedException {
        var health = HttpRequest.newBuilder(base.resolve("health")).timeout(healthTimeout).GET().build();
        var status = mapper.readTree(send(health));
        if (status == null || !"ok".equals(status.path("status").asText()) || !status.path("neo4j").asBoolean()) {
            throw new IOException("Sidecar health check failed.");
        }

        var payload = mapper.createObjectNode();
        payload.set("email", mapper.valueToTree(email));
        payload.put("mode", mode == Mode.GRAPHRAG ? "graphrag" : "flatrag");
        payload.set("context", mapper.valueToTree(context));
        var request = HttpRequest.newBuilder(base.resolve("agents/reply")).timeout(replyTimeout)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload.toString())).build();
        GeneratedReply result = mapper.readerFor(GeneratedReply.class)
                .with(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                        DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .readValue(send(request));
        if (result == null || result.agentTrace().isEmpty()) throw new IOException("Missing agent trace.");
        return result;
    }

    private String send(HttpRequest request) throws IOException, InterruptedException {
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new IOException("Sidecar returned HTTP " + response.statusCode());
        return response.body();
    }
}
