package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.GeneratedReply;
import com.example.ai_mail.model.GraphContextBundle;
import com.example.ai_mail.model.GraphContextBundle.Citations;
import com.example.ai_mail.model.ReplyEmail;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class CrewAiClientServiceTest {
    private final GraphRagRetrievalService graph = mock(GraphRagRetrievalService.class);
    private final FlatRagRetrievalService flat = mock(FlatRagRetrievalService.class);
    private final ReplyGenerationService nativeReplies = mock(ReplyGenerationService.class);
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
            .disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final Email email = new Email("42", "sam@example.test", "Review?", "Can you review?",
            LocalDateTime.of(2026, 7, 1, 12, 35));
    private final Citations citations = new Citations(List.of("zoho:42"), List.of(), List.of());
    private final GraphContextBundle context = new GraphContextBundle("message evidence", citations);
    private final GeneratedReply nativeResult = new GeneratedReply("First", "Tone checked", "Reply", false, null,
            citations, List.of());
    private HttpServer server;
    private String url;

    @BeforeEach
    void setup() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        url = "http://127.0.0.1:" + server.getAddress().getPort();
        server.start();
        when(graph.retrieve(email)).thenReturn(context);
        when(flat.retrieve(email)).thenReturn(context);
        when(nativeReplies.generate(ReplyEmail.from(email), context)).thenReturn(nativeResult);
    }

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    @Test
    void healthySidecarReceivesTheSelectedEvidenceAndReturnsAgentTrace() {
        var received = new AtomicReference<JsonNode>();
        server.createContext("/health", exchange -> respond(exchange, "{\"status\":\"ok\",\"neo4j\":true}"));
        server.createContext("/agents/reply", exchange -> {
            received.set(mapper.readTree(exchange.getRequestBody()));
            respond(exchange, """
                    {"draftV1":"Draft","finalReply":"Refined","critiqueNotes":"Checked","muted":false,
                     "muteReason":null,"citations":{"emailIds":["zoho:42"],"topics":[],"taskIds":[]},
                     "agentTrace":["triage","research","draft","refine"]}
                    """);
        });
        var result = client(true).generate(email, CrewAiClientService.Mode.FLATRAG, true);
        assertThat(result.agentTrace()).containsExactly("triage", "research", "draft", "refine");
        assertThat(received.get().path("mode").asText()).isEqualTo("flatrag");
        assertThat(received.get().at("/email/messageId").asText()).isEqualTo("zoho:42");
        assertThat(received.get().at("/email/receivedAt").asText()).isEqualTo("2026-07-01T12:35:00");
        assertThat(received.get().at("/context/contextText").asText()).isEqualTo(context.contextText());
        verifyNoInteractions(nativeReplies, graph);
    }

    @Test
    void stoppedSidecarFallsBackUsingTheSameRetrievedBundle() {
        server.stop(0);
        server = null;
        assertThat(client(true).generate(email, CrewAiClientService.Mode.GRAPHRAG, true)).isEqualTo(nativeResult);
        verify(graph).retrieve(email);
        verify(nativeReplies).generate(ReplyEmail.from(email), context);
        verifyNoInteractions(flat);
    }

    @Test
    void offlineSidecarAndRejectedRefinementStillReturnAnEditableDraft() throws Exception {
        server.stop(0);
        server = null;
        var chat = mock(NvidiaService.class);
        var draft = mapper.createObjectNode().put("disposition", "DRAFT").put("draftV1", "Can you share the file?");
        var invalid = mapper.createObjectNode().put("finalReply", "Review is due 2099-01-01 [fake].");
        when(chat.completeJson(anyString(), any())).thenReturn(draft, invalid);
        var service = new CrewAiClientService(graph, flat, new ReplyGenerationService(chat, mapper),
                mapper, url, true, 1500, 2000);

        var result = service.generate(email, CrewAiClientService.Mode.GRAPHRAG, true);
        assertThat(result.finalReply()).isEqualTo("Can you share the file?");
        assertThat(result.citations()).isEqualTo(citations);
        assertThat(mapper.valueToTree(result).path("reviewRequired").asBoolean()).isTrue();
        assertThat(result.agentTrace()).isEmpty();
    }

    @Test
    void missingOptionalModelFieldsDoNotBlockTheReply() {
        var chat = mock(NvidiaService.class);
        when(chat.completeJson(anyString(), any())).thenReturn(
                mapper.createObjectNode().put("draftV1", "First draft"),
                mapper.createObjectNode().put("finalReply", "Can you share the file?"));
        var service = new CrewAiClientService(graph, flat, new ReplyGenerationService(chat, mapper),
                mapper, url, false, 1500, 2000);

        var result = service.generate(email, CrewAiClientService.Mode.GRAPHRAG, true);
        assertThat(result.finalReply()).isEqualTo("Can you share the file?");
        assertThat(result.isReviewRequired()).isFalse();
        assertThat(result.citations()).isEqualTo(citations);
        verify(chat, times(2)).completeJson(anyString(), any());
    }

    @Test
    void malformedSidecarReplyFallsBack() {
        server.createContext("/health", exchange -> respond(exchange, "{\"status\":\"ok\",\"neo4j\":true}"));
        server.createContext("/agents/reply", exchange -> respond(exchange, "{\"muted\":false}"));
        assertThat(client(true).generate(email, CrewAiClientService.Mode.GRAPHRAG, true)).isEqualTo(nativeResult);
    }

    @Test
    void disabledOrBypassedSidecarUsesNativeAndKnownFyiSkipsBoth() {
        var hits = new java.util.concurrent.atomic.AtomicInteger();
        server.createContext("/health", exchange -> {
            hits.incrementAndGet();
            respond(exchange, "{}");
        });
        assertThat(client(false).generate(email, CrewAiClientService.Mode.FLATRAG, true)).isEqualTo(nativeResult);
        assertThat(client(true).generate(email, CrewAiClientService.Mode.FLATRAG, false)).isEqualTo(nativeResult);
        var fyi = new Email("fyi", "sam@example.test", "FYI: receipt", "No response needed.", null);
        assertThat(client(true).generate(fyi, CrewAiClientService.Mode.GRAPHRAG, true).muted()).isTrue();
        assertThat(hits).hasValue(0);
        verifyNoInteractions(graph);
    }

    private CrewAiClientService client(boolean enabled) {
        return new CrewAiClientService(graph, flat, nativeReplies, mapper, url, enabled, 1500, 2000);
    }

    private static void respond(HttpExchange exchange, String body) throws IOException {
        try (exchange) {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
        }
    }
}
