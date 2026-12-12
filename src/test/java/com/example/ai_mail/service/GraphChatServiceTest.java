package com.example.ai_mail.service;

import com.example.ai_mail.repository.EmailRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class GraphChatServiceTest {
    @Test void acceptsOnlyQuotesThatAppearInTheCitedMessage() throws Exception {
        var mapper = new ObjectMapper();
        var nvidia = mock(NvidiaService.class);
        var emails = mock(EmailService.class);
        var fixture = new RagTestGraph();
        when(emails.findById(1)).thenReturn(fixture.email);
        var graph = new GraphRagRetrievalService(new RagEvidenceReader(Optional.empty(), "", 3, 500));
        var service = new GraphChatService(mock(GraphSessions.class), Optional.empty(), mock(EmailRepository.class),
                emails, graph, nvidia, mapper);
        when(nvidia.completeJson(anyString(), any())).thenReturn(mapper.readTree("""
                {"answer":"A review is requested.","sources":[{"messageId":"client's review","quote":"Please review this."}]}
                """), mapper.readTree("""
                {"answer":"Approved.","sources":[{"messageId":"client's review","quote":"Approved."}]}
                """));
        assertThat(service.ask("What is needed?", 1L).evidenceSnippets()).containsExactly("Please review this.");
        assertThat(service.ask("Is this approved?", 1L).citations()).isEmpty();
    }
}
