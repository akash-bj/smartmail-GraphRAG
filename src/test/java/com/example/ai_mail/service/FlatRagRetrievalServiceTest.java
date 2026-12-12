package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import org.junit.jupiter.api.Test;
import org.neo4j.driver.QueryConfig;
import org.neo4j.driver.RoutingControl;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class FlatRagRetrievalServiceTest {
    @Test
    void queriesOnlyTheVectorIndexAndCitesTheSourceAndActualHits() {
        var graph = new RagTestGraph();
        String cypher = FlatRagRetrievalService.SIMILAR_EMAILS;
        var query = graph.stub(cypher, RagTestGraph.row("Similar email", "previous", List.of(), null,
                Map.of("subject", "Earlier review", "body", "Design approved", "similarity", .95)));
        var bundle = new FlatRagRetrievalService(graph.reader).retrieve(graph.email);

        assertThat(bundle.citations().emailIds()).containsExactly(graph.email.getMessageId(), "previous");
        assertThat(bundle.citations().topics()).isEmpty();
        assertThat(bundle.citations().taskIds()).isEmpty();
        assertThat(bundle.contextText()).contains(graph.email.getBody(), "Design approved", "[email previous]");
        assertThat(cypher).contains("db.index.vector.queryNodes", "$topK + 1", "node <> root", "LIMIT $topK")
                .doesNotContain(")-[", graph.email.getMessageId(), graph.email.getBody());
        verify(query).withConfig(QueryConfig.builder().withRouting(RoutingControl.READ).withDatabase("mail-db").build());
        verify(query).withParameters(argThat(params -> params.get("messageId").equals(graph.email.getMessageId())
                && params.get("index").equals("email_embedding_index") && params.get("topK").equals(3)));
        verify(graph.driver).executableQuery(cypher);
        verifyNoMoreInteractions(graph.driver);
    }

    @Test
    void legacyZohoMessageStillSuppliesContextWhenNeo4jIsDisabled() {
        var email = new Email("123", "old@example.test", "Legacy", "Original body", null);
        var reader = new RagEvidenceReader(Optional.empty(), "", 5, 8);
        var bundle = new FlatRagRetrievalService(reader).retrieve(email);
        assertThat(bundle.citations().emailIds()).containsExactly("zoho:123");
        assertThat(bundle.contextText()).contains("Original").doesNotContain("Original body");
    }
}
