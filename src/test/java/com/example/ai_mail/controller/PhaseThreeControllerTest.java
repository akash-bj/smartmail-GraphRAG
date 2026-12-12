package com.example.ai_mail.controller;

import com.example.ai_mail.config.SecurityConfiguration;
import com.example.ai_mail.service.CalendarService;
import com.example.ai_mail.service.DashboardService;
import com.example.ai_mail.service.GraphChatService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({CalendarController.class, ChatController.class, DashboardController.class})
@Import(SecurityConfiguration.class)
@ActiveProfiles("test")
@WithMockUser
class PhaseThreeControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean CalendarService calendar;
    @MockitoBean GraphChatService chat;
    @MockitoBean DashboardService dashboard;

    private final Instant start = Instant.parse("2026-05-01T12:00:00Z");
    private CalendarService.Event event(String status) {
        return new CalendarService.Event("Budget, Q2", start, start.plusSeconds(1800), "HQ",
                List.of("p@example.test"), status, true, "https://calendar.google.com/calendar/render");
    }

    @Test void checksProposalAndConfirmsDisplayedSlot() throws Exception {
        when(calendar.proposal(1)).thenReturn(event("PROPOSED"));
        when(calendar.confirm(1, start)).thenReturn(event("CONFIRMED"));
        mvc.perform(get("/api/emails/1/meeting-proposal")).andExpect(status().isOk())
                .andExpect(jsonPath("$.conflict").value(true)).andExpect(jsonPath("$.start").value(start.toString()));
        mvc.perform(post("/api/emails/1/schedule").with(csrf().asHeader()).param("expectedStart", start.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.googleCalendarUrl").exists());
    }

    @Test void downloadsCalendarAttachment() throws Exception {
        when(calendar.proposal(1)).thenReturn(event("CONFIRMED"));
        mvc.perform(get("/api/emails/1/calendar.ics")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/calendar"))
                .andExpect(header().string("Content-Disposition", containsString("meeting-1.ics")))
                .andExpect(content().string(containsString("SUMMARY:Budget\\, Q2\r\n")))
                .andExpect(content().string(containsString("DTSTART:20260501T120000Z\r\n")));
    }

    @Test void requiresCsrfForBothPosts() throws Exception {
        mvc.perform(post("/api/emails/1/schedule")).andExpect(status().isForbidden());
        mvc.perform(post("/api/chat")).andExpect(status().isForbidden());
        verifyNoInteractions(calendar, chat);
    }

    @Test void acceptsMailboxQuestionAndRejectsBlankQuestion() throws Exception {
        when(chat.ask("When?", null)).thenReturn(new GraphChatService.Answer("Friday",
                List.of(new GraphChatService.Citation("source", 1L)), List.of("Meet Friday")));
        mvc.perform(post("/api/chat").with(csrf().asHeader()).contentType("application/json")
                        .content("{\"question\":\"When?\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.citations[0].emailId").value(1))
                .andExpect(jsonPath("$.evidenceSnippets[0]").value("Meet Friday"));
        mvc.perform(post("/api/chat").with(csrf()).contentType("application/json")
                        .content("{\"question\":\" \"}")).andExpect(status().isBadRequest());
    }

    @Test void servesDashboardAndBothDataSets() throws Exception {
        when(dashboard.overview()).thenReturn(Map.of("nodes", List.of(Map.of("type","Meeting")), "edges",List.of()));
        when(dashboard.summary()).thenReturn(Map.of("categories",Map.of("WORK",2L)));
        mvc.perform(get("/dashboard")).andExpect(status().isOk()).andExpect(view().name("dashboard"))
                .andExpect(content().string(containsString("vis-network@10.1.5")));
        mvc.perform(get("/api/graph/overview")).andExpect(jsonPath("$.nodes[0].type").value("Meeting"));
        mvc.perform(get("/api/analytics/summary")).andExpect(jsonPath("$.categories.WORK").value(2));
    }
}
