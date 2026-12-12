package com.example.ai_mail.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;

class GraphRagRetrievalServiceTest {
    @Test
    void joinsVectorAndNeighborhoodEvidenceWithChronologicalSentimentAndDeduplicatedCitations() {
        var graph = new RagTestGraph();
        graph.stub(FlatRagRetrievalService.SIMILAR_EMAILS,
                RagTestGraph.row("Similar email", "e1", List.of(), null, Map.of("subject", "Budget")));
        String cypher = GraphRagRetrievalService.NEIGHBORHOOD;
        var neighborhood = graph.stub(cypher,
                RagTestGraph.row("Open action item", "e1", List.of("Budget"), "e1#0",
                        Map.of("description", "Revise forecast", "status", "PENDING")),
                RagTestGraph.row("Related meeting", "e2", List.of("Budget"), null,
                        Map.of("meetingId", "e2", "locationOrTopic", "Board room")),
                RagTestGraph.row("Sender history", "e1", List.of(), null, Map.of("sentiment", -1)),
                RagTestGraph.row("Sender history", "e2", List.of(), null, Map.of("sentiment", 1)),
                RagTestGraph.row("Thread email", "e3", List.of("Review"), null, Map.of("threadId", "conversation")));

        var bundle = new GraphRagRetrievalService(graph.reader).retrieve(graph.email);

        assertThat(bundle.citations().emailIds()).containsExactly(graph.email.getMessageId(), "e1", "e2", "e3");
        assertThat(bundle.citations().topics()).containsExactly("Budget", "Review");
        assertThat(bundle.citations().taskIds()).containsExactly("e1#0");
        assertThat(bundle.contextText()).contains("Similar email", "Revise forecast", "[task e1#0]",
                "Board room", "conversation", "Sender sentiment trend (oldest to newest): e1 (-1) → e2 (1)");
        assertThat(cypher).contains("LIMIT 5", "[:SENT]", "[:IN_THREAD]", "[:HAS_TASK]",
                "[:MENTIONS]", "[:REQUESTS]", "$messageId", "$openStatuses")
                .doesNotContain(graph.email.getMessageId(), graph.email.getBody())
                .doesNotMatch("(?is).*\\b(CREATE|MERGE|SET|DELETE|DETACH|DROP)\\b.*");
        verify(neighborhood).withParameters(argThat(params -> params.get("messageId").equals(graph.email.getMessageId())
                && params.get("openStatuses").equals(List.of("PENDING", "IN_PROGRESS", "OPEN"))));
    }

    @Test
    void missingProjectionReturnsOnlyIncomingEvidence() {
        var graph = new RagTestGraph();
        graph.stub(FlatRagRetrievalService.SIMILAR_EMAILS);
        graph.stub(GraphRagRetrievalService.NEIGHBORHOOD);
        var bundle = new GraphRagRetrievalService(graph.reader).retrieve(graph.email);
        assertThat(bundle.citations().emailIds()).containsExactly(graph.email.getMessageId());
        assertThat(bundle.citations().topics()).isEmpty();
        assertThat(bundle.citations().taskIds()).isEmpty();
        assertThat(bundle.contextText()).contains(graph.email.getBody()).doesNotContain("trend", "Similar email");
    }
}
