package com.example.ai_mail.controller;

import com.example.ai_mail.model.IncomingEmail;
import com.example.ai_mail.model.TriageResult;
import com.example.ai_mail.repository.EmailRepository;
import com.example.ai_mail.service.KnowledgeGraphService;
import com.example.ai_mail.service.NvidiaService;
import com.example.ai_mail.service.ZohoService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class IngestionIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private EmailRepository repository;
    @Autowired private ObjectMapper mapper;
    @MockitoBean private NvidiaService chat;
    @MockitoBean private KnowledgeGraphService graph;
    @MockitoBean private ZohoService zoho;
    private final TriageResult facts = new TriageResult("LLM", "WORK", 0.95, -1, List.of("Q2 Report"),
            List.of(new TriageResult.ActionItem("Check budget", "accounting@example.org", "2026-07-03", "PENDING")),
            null, 0, 0);
    private static final String CSV_ROW = "message_id,thread_id,sender_email,subject,body\n"
            + "123,review,amy@example.org,Q2 Report,Please check the budget.\n";

    @BeforeEach
    void prepare() {
        repository.deleteAll();
        when(chat.extract(any())).thenReturn(facts);
    }

    @Test
    void storesRawEmailAndExtractionThenRetriesOnlyTheFailedGraphProjection() throws Exception {
        doThrow(new IllegalStateException("temporarily offline")).doNothing().when(graph).upsert(any(), any());
        upload(CSV_ROW).andExpect(status().isOk()).andExpect(jsonPath("$.failed").value(1));
        var email = repository.findAll().getFirst();
        assertThat(email.isGraphIndexed()).isFalse();
        assertThat(email.getTriage()).isEqualTo(facts);
        upload(CSV_ROW).andExpect(jsonPath("$.updated").value(1));
        upload(CSV_ROW).andExpect(jsonPath("$.updated").value(1));
        assertThat(repository.findAll().getFirst().isGraphIndexed()).isTrue();
        verify(chat).extract(any());
        verify(graph, times(2)).upsert(any(), eq(facts));
        mvc.perform(get("/mail/" + email.getId()).with(user("user")))
                .andExpect(status().isOk()).andExpect(content().string(containsString("Check budget")));
        upload(CSV_ROW.replace("Please check", "Please confirm")).andExpect(jsonPath("$.updated").value(1));
        verify(chat, times(2)).extract(any());
        verify(graph, times(3)).upsert(any(), eq(facts));
    }

    @Test
    void zohoAndCsvUseTheSameRulesAndKeepDistinctMessagesWithTheSameExternalId() throws Exception {
        String subject = "Claim your free prize";
        when(zoho.getEmails()).thenReturn(mapper.readTree("""
                {"data":[{"messageId":"123","threadId":"review","folderId":"f","fromAddress":"amy@example.org",
                "toAddress":"Bo <bo@example.org>","subject":"Claim your free prize"}]}
                """));
        when(zoho.getEmailContent("f", "123")).thenReturn("Offer enclosed.");
        mvc.perform(post("/sync").with(user("user")).with(csrf())).andExpect(redirectedUrl("/mailbox"));
        upload(CSV_ROW.replace("Q2 Report", subject)).andExpect(jsonPath("$.imported").value(1));
        assertThat(repository.count()).isEqualTo(2);
        var messages = ArgumentCaptor.forClass(IncomingEmail.class);
        var triages = ArgumentCaptor.forClass(TriageResult.class);
        verify(graph, times(2)).upsert(messages.capture(), triages.capture());
        assertThat(messages.getAllValues()).extracting(IncomingEmail::messageId).containsExactly("zoho:123", "123");
        assertThat(messages.getAllValues().getFirst().recipientEmails()).containsExactly("bo@example.org");
        assertThat(triages.getAllValues()).extracting(TriageResult::triageStage).containsOnly("REGEX");
        verifyNoInteractions(chat);
    }

    @Test
    void keepsEmailWhenModelFailsAndRecoversOnReplay() throws Exception {
        when(chat.extract(any())).thenThrow(new IllegalStateException("offline")).thenReturn(facts);
        upload(CSV_ROW).andExpect(jsonPath("$.failed").value(1));
        assertThat(repository.count()).isEqualTo(1);
        assertThat(repository.findAll().getFirst().getTriage()).isNull();
        verifyNoInteractions(graph);
        upload(CSV_ROW).andExpect(jsonPath("$.updated").value(1));
        verify(graph).upsert(any(), eq(facts));
    }

    @Test
    void benchmarkUploadReturnsTheActualDatabaseId() throws Exception {
        var response = mvc.perform(multipart("/api/ingest/csv").file(file(CSV_ROW))
                        .param("benchmark", "true").with(user("user")).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result.imported").value(1))
                .andReturn().getResponse();
        long id = mapper.readTree(response.getContentAsString()).get("emailId").asLong();
        assertThat(repository.findById(id)).isPresent();
        upload(CSV_ROW).andExpect(jsonPath("$.emailId").doesNotExist());
    }

    @Test
    void batchActionLoadsPackagedDatasetAndReportsCounts() throws Exception {
        mvc.perform(post("/mailbox/import/sample").with(user("user")).with(csrf()))
                .andExpect(redirectedUrl("/mailbox"))
                .andExpect(flash().attribute("message", "CSV import complete. 200 imported, 0 updated, 0 failed."));
        assertThat(repository.count()).isEqualTo(200);
        var regexResults = repository.findAll().stream()
                .map(email -> email.getTriage())
                .filter(triage -> triage.triageStage().equals("REGEX"))
                .toList();
        assertThat(regexResults.stream().collect(Collectors.groupingBy(TriageResult::category, Collectors.counting())))
                .isEqualTo(Map.of("SPAM", 20L, "GENERAL", 20L, "MEETING", 16L));
        assertThat(regexResults).allMatch(triage -> triage.llmCallsSkipped() == 1);
        verify(chat, times(144)).extract(any());
    }

    @Test
    void rejectsInvalidUploadAndEnforcesCsrf() throws Exception {
        upload("wrong\nvalue").andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/ingest/csv").file(file(CSV_ROW)).with(user("user")))
                .andExpect(status().isForbidden());
        assertThat(repository.count()).isZero();
    }

    private ResultActions upload(String data) throws Exception {
        return mvc.perform(multipart("/api/ingest/csv").file(file(data)).with(user("user")).with(csrf()));
    }

    private MockMultipartFile file(String contents) {
        return new MockMultipartFile("file", "inbox.csv", "text/csv", contents.getBytes(StandardCharsets.UTF_8));
    }
}
