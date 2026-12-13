package com.example.ai_mail.controller;

import com.example.ai_mail.config.SecurityConfiguration;
import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.GeneratedReply;
import com.example.ai_mail.model.GraphContextBundle;
import com.example.ai_mail.service.CrewAiClientService;
import com.example.ai_mail.service.EmailNotFoundException;
import com.example.ai_mail.service.EmailService;
import com.example.ai_mail.service.GraphRagRetrievalService;
import com.example.ai_mail.service.NvidiaService;
import com.example.ai_mail.service.ReplyGenerationService.UnsupportedReplyDateException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(ReplyController.class)
@ActiveProfiles("test")
@Import(SecurityConfiguration.class)
class ReplyControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean EmailService emails;
    @MockitoBean GraphRagRetrievalService graph;
    @MockitoBean CrewAiClientService replies;
    private final Email source = new Email("1", "sender@example.test", "Review", "Please review", null);
    private static final String GENERATE = "/api/emails/1/generate-reply";

    @Test
    void contextReturnsGroundedEvidenceForTheSqlId() throws Exception {
        when(emails.findById(1)).thenReturn(source);
        when(graph.retrieve(source)).thenReturn(new GraphContextBundle("Incoming email", new GraphContextBundle.Citations(
                List.of("zoho:1"), List.of("Renewal"), List.of())));
        mvc.perform(get("/api/emails/1/graph-context").with(user("test-user")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.citations.emailIds[0]").value("zoho:1"))
                .andExpect(jsonPath("$.contextText").value("Incoming email"));
    }

    @Test
    void supportsDefaultsAndFlatNativeOverride() throws Exception {
        when(emails.findById(1)).thenReturn(source);
        when(replies.generate(eq(source), any(), anyBoolean())).thenReturn(GeneratedReply.muted("Spam", "zoho:1"));
        mvc.perform(post(GENERATE).with(user("test-user")).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.muted").value(true));
        mvc.perform(post(GENERATE).param("mode", "flatrag").param("useCrewAi", "false")
                        .with(user("test-user")).with(csrf())).andExpect(status().isOk());
        verify(replies).generate(source, CrewAiClientService.Mode.GRAPHRAG, true);
        verify(replies).generate(source, CrewAiClientService.Mode.FLATRAG, false);
    }

    @Test
    void returnsBadGatewayWhenRefinementStillCitesAnUnsupportedDate() throws Exception {
        when(emails.findById(1)).thenReturn(source);
        when(replies.generate(source, CrewAiClientService.Mode.GRAPHRAG, true))
                .thenThrow(new UnsupportedReplyDateException());
        mvc.perform(post(GENERATE).with(user("test-user")).with(csrf()))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("could not be verified")));
    }

    @Test
    void reportsRateLimitAfterTransportRetries() throws Exception {
        when(emails.findById(1)).thenReturn(source);
        when(replies.generate(source, CrewAiClientService.Mode.GRAPHRAG, true))
                .thenThrow(new NvidiaService.ProviderException(429));
        mvc.perform(post(GENERATE).with(user("test-user")).with(csrf()))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("rate limit")));
    }

    @Test
    void rejectsInvalidIdsModesAndBooleans() throws Exception {
        mvc.perform(get("/api/emails/0/graph-context").with(user("test-user"))).andExpect(status().isBadRequest());
        mvc.perform(post(GENERATE).param("mode", "other").with(user("test-user")).with(csrf()))
                .andExpect(status().isBadRequest());
        mvc.perform(post(GENERATE).param("useCrewAi", "maybe").with(user("test-user")).with(csrf()))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(emails, graph, replies);
    }

    @Test
    void preservesMissingEmailAndSecurityResponses() throws Exception {
        when(emails.findById(99)).thenThrow(new EmailNotFoundException(99));
        mvc.perform(get("/api/emails/99/graph-context").with(user("test-user"))).andExpect(status().isNotFound());
        mvc.perform(get("/api/emails/1/graph-context")).andExpect(status().is3xxRedirection());
        mvc.perform(post(GENERATE).with(user("test-user"))).andExpect(status().isForbidden());
    }
}
