package com.example.ai_mail.service;

import com.example.ai_mail.model.IncomingEmail;
import com.example.ai_mail.model.TriageResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class HybridTriageServiceTest {
    private final TriageProvider provider = mock(TriageProvider.class);
    private final HybridTriageService service = new HybridTriageService(provider, 5000);

    @Test
    void spamAndAutomatedNotificationsSkipTheProvider() {
        var spam = service.triage(email("promotions@example.test", "Claim your prize today", "Act now!"));
        var alert = service.triage(email("no-reply@example.test", "Nightly build passed", "Version 25 is ready."));

        assertThat(spam.category()).isEqualTo("SPAM");
        assertThat(alert.category()).isEqualTo("GENERAL");
        assertThat(alert.topics()).contains("Automated Alert");
        for (var result : List.of(alert, spam)) {
            assertThat(result.triageStage()).isEqualTo("REGEX");
            assertThat(result.llmCallsSkipped()).isEqualTo(1);
            assertThat(result.latencySavedMs()).isBetween(1L, 5000L);
        }
        verifyNoInteractions(provider);
    }

    @Test
    void extractsCalendarDetailsEvenFromAnAutomatedSender() {
        var email = email("no-reply@example.test", "Calendar invite: Q2 Report", """
                BEGIN:VCALENDAR
                METHOD:REQUEST
                BEGIN:VEVENT
                DTSTART;TZID=Asia/Kolkata:20260416T143000
                DTEND:20260416T100000Z
                ORGANIZER;CN=Amanda:mailto:amanda@example.test
                ATTENDEE;CN=Maya:mailto:maya@example.test
                SUMMARY:Q2 Report
                LOCATION:Room 3
                END:VEVENT
                END:VCALENDAR
                """);

        var result = service.triage(email);
        assertThat(result.triageStage()).isEqualTo("REGEX");
        assertThat(result.category()).isEqualTo("MEETING");
        assertThat(result.topics()).containsExactly("Q2 Report");
        assertThat(result.meetingRequest()).isEqualTo(new TriageResult.MeetingRequest(
                "2026-04-16T09:00:00Z", "2026-04-16T10:00:00Z",
                List.of("amanda@example.test", "maya@example.test"), "Room 3"));
        verifyNoInteractions(provider);
    }

    @Test
    void ambiguousWorkAndSchedulingGoToTheProviderWithTheirContext() {
        var email = email("maya@example.test", "Q2 report", "Would tomorrow morning work to review the totals?");
        var expected = new TriageResult("LLM", "MEETING", 0.85, 0, List.of("Q2 report"),
                List.of(), new TriageResult.MeetingRequest(null, null, List.of(), "Review the totals"), 0, 0);
        when(provider.extract(email)).thenReturn(expected);

        assertThat(service.triage(email)).isEqualTo(expected);
        verify(provider).extract(email);
    }

    private static IncomingEmail email(String sender, String subject, String body) {
        return new IncomingEmail("msg-1", "thread-1", "Sender", sender, List.of("reader@example.test"),
                subject, body, null);
    }
}
