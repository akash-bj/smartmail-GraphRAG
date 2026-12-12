package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.TriageResult;
import com.example.ai_mail.repository.EmailRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.transaction.PlatformTransactionManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailServiceTest {
    private final EmailRepository repository = mock(EmailRepository.class);
    private final NvidiaService nvidia = mock(NvidiaService.class);
    private final ZohoService zoho = mock(ZohoService.class);
    private final HybridTriageService triage = mock(HybridTriageService.class);
    private final EmailService service = new EmailService(repository, nvidia, zoho,
            new EmailIngestionService(repository, triage, Optional.empty(), mock(PlatformTransactionManager.class)));

    @BeforeEach
    void configureTriage() {
        when(triage.triage(any())).thenReturn(new TriageResult("LLM", "WORK", 0.9, 0,
                List.of(), List.of(), null, 0, 0));
    }

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void continuesSyncAfterOneMessageFails() throws Exception {
        JsonNode messages = mapper.readTree("""
                {"data":[
                  {"messageId":"bad","folderId":"f","fromAddress":"a@example.test","subject":"Bad"},
                  {"messageId":"good","folderId":"f","fromAddress":"b@example.test","subject":"Good"}
                ]}
                """);
        when(zoho.getEmails()).thenReturn(messages);
        when(zoho.getEmailContent("f", "bad")).thenThrow(new IllegalStateException("temporary error"));
        when(zoho.getEmailContent("f", "good")).thenReturn("body");
        when(repository.findByZohoMessageId("good")).thenReturn(Optional.empty());

        SyncResult result = service.sync();

        assertThat(result).isEqualTo(new SyncResult(1, 0, 1));
        verify(repository).save(any(Email.class));
    }

    @Test
    void changedBodyClearsAnalysisAndUnchangedBodyKeepsIt() throws Exception {
        JsonNode messages = mapper.readTree("""
                {"data":[{"messageId":"one","folderId":"f","fromAddress":"a@example.test",
                  "subject":"Subject","receivedTime":"1735689600000"}]}
                """);
        Email existing = new Email("one", "old@example.test", "Old subject", "old body", null);
        existing.setAnalysis("Positive", "Old summary", "Old reply");
        when(zoho.getEmails()).thenReturn(messages, messages);
        when(zoho.getEmailContent("f", "one")).thenReturn("new body");
        when(repository.findByZohoMessageId("one")).thenReturn(Optional.of(existing));

        assertThat(service.sync()).isEqualTo(new SyncResult(0, 1, 0));
        assertThat(existing.isAnalyzed()).isFalse();
        assertThat(existing.getBody()).isEqualTo("new body");
        assertThat(existing.getReceivedAt()).isNotNull();

        existing.setAnalysis("Neutral", "Kept summary", "Kept reply");
        assertThat(service.sync()).isEqualTo(new SyncResult(0, 1, 0));
        assertThat(existing.getTone()).isEqualTo("Neutral");
        assertThat(existing.getSummary()).isEqualTo("Kept summary");
        assertThat(existing.getReply()).isEqualTo("Kept reply");
        verify(repository, times(2)).findByZohoMessageId("one");
    }
}
