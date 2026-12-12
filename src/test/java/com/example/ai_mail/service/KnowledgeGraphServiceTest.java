package com.example.ai_mail.service;

import com.example.ai_mail.model.IncomingEmail;
import com.example.ai_mail.model.TriageResult;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.neo4j.core.Neo4jClient;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class KnowledgeGraphServiceTest {
    private final Neo4jClient client = mock(Neo4jClient.class);
    private final EmbeddingService embeddings = new HashEmbeddingService(8);
    private final IncomingEmail email = new IncomingEmail("id-1", "thread-B", "Alex", "Alex@example.test",
            List.of("lee@example.test"), "April review", "Reschedule?", LocalDateTime.of(2026, 3, 24, 14, 0));
    private final TriageResult extraction = new TriageResult("LLM", "WORK", .9, -1, List.of("Budget"),
            List.of(new TriageResult.ActionItem("Send budget", "lee@example.test", null, "PENDING")),
            new TriageResult.MeetingRequest(null, null, List.of("lee@example.test"), "HQ"), 0, 0);

    @Test
    @SuppressWarnings("unchecked")
    void submitsAllEntitiesAndTheirStableKeysInOneParameterizedWrite() {
        var statement = mock(Neo4jClient.UnboundRunnableSpec.class);
        var bound = mock(Neo4jClient.RunnableSpec.class);
        when(client.query(anyString())).thenReturn(statement);
        when(statement.bindAll(anyMap())).thenReturn(bound);

        new KnowledgeGraphService(client, embeddings, 6000).upsert(email, extraction);

        ArgumentCaptor<String> cypher = ArgumentCaptor.forClass(String.class);
        verify(client).query(cypher.capture());
        assertThat(cypher.getValue()).contains(":SENT]", ":SENT_TO]", ":IN_THREAD]", ":MENTIONS]", ":HAS_TASK]", ":REQUESTS]")
                .doesNotContain(email.body(), email.senderEmail());
        ArgumentCaptor<Map<String, Object>> params = ArgumentCaptor.forClass(Map.class);
        verify(statement).bindAll(params.capture());
        assertThat(params.getValue()).containsEntry("messageId", "id-1").containsEntry("threadId", "thread-B")
                .containsEntry("embedding", embeddings.embed("April review\nReschedule?"))
                .containsEntry("senders", List.of("alex@example.test"))
                .containsEntry("recipients", List.of("lee@example.test"))
                .containsEntry("topics", List.of("Budget"));
        Map<String, Object> properties = (Map<String, Object>) params.getValue().get("email");
        assertThat(properties).containsEntry("sentiment", -1).containsEntry("receivedAt", email.receivedAt().atOffset(ZoneOffset.UTC));
        var tasks = (List<Map<String, Object>>) params.getValue().get("tasks");
        assertThat(tasks.getFirst()).containsEntry("taskId", "id-1#0").containsEntry("dueDate", null);
        var meetings = (List<Map<String, Object>>) params.getValue().get("meetings");
        assertThat(meetings.getFirst()).containsEntry("locationOrTopic", "HQ").containsEntry("proposedStart", null);
        verify(bound).run();
    }

    @Test
    void embeddingFailureLeavesGraphUntouchedAndCanBeRetried() {
        EmbeddingService unavailable = text -> { throw new IllegalStateException("service down"); };
        assertThatThrownBy(() -> new KnowledgeGraphService(client, unavailable, 6000).upsert(email, extraction))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(client);
    }
}
