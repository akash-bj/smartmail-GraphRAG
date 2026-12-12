package com.example.ai_mail.service;

import com.example.ai_mail.model.IncomingEmail;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import static com.example.ai_mail.service.EmailIngestionService.Outcome.IMPORTED;
import static com.example.ai_mail.service.EmailIngestionService.Source.CSV;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CsvIngestionServiceTest {
    private final EmailIngestionService pipeline = mock(EmailIngestionService.class);
    private final CsvIngestionService csv = new CsvIngestionService(pipeline);

    @Test
    void readsEnronHeadersQuotedRecipientsMultilineBodyAndUtcDates() throws IOException {
        when(pipeline.ingest(eq(CSV), any())).thenReturn(IMPORTED);
        String file = """
                message_id,thread_id,sender_name,sender_email,recipient_emails,subject,body,timestamp
                <123>,T-1,Ada Bell,ADA@example.com,"Bo <bo@example.com>; cy@example.com","Budget, Q2","Line one
                Line two",2026-05-04T10:30:00+05:30
                """;
        assertThat(read("\ufeff" + file)).isEqualTo(new SyncResult(1, 0, 0));
        var message = ArgumentCaptor.forClass(IncomingEmail.class);
        verify(pipeline).ingest(eq(CSV), message.capture());
        assertThat(message.getValue()).isEqualTo(new IncomingEmail("<123>", "T-1", "Ada Bell", "ada@example.com",
                java.util.List.of("bo@example.com", "cy@example.com"), "Budget, Q2", "Line one\nLine two",
                LocalDateTime.of(2026, 5, 4, 5, 0)));
    }

    @Test
    void derivesStableIdsAndReplyThreadsAndContinuesAfterAnEmptyRow() throws IOException {
        when(pipeline.ingest(eq(CSV), any())).thenReturn(IMPORTED);
        String file = """
                From, Subject, Date
                Jane <JANE@example.com>,Q2 Report,"Mon, 14 May 2001 16:39:00 -0700 (PDT)"
                ,,
                jane@example.com,Re: Q2 Report,unknown
                """;
        assertThat(read(file)).isEqualTo(new SyncResult(2, 0, 1));
        assertThat(read(file)).isEqualTo(new SyncResult(2, 0, 1));
        var messages = ArgumentCaptor.forClass(IncomingEmail.class);
        verify(pipeline, times(4)).ingest(eq(CSV), messages.capture());
        var first = messages.getAllValues().getFirst();
        var reply = messages.getAllValues().get(1);
        assertThat(first.senderName()).isEqualTo("Jane");
        assertThat(first.receivedAt()).isEqualTo(LocalDateTime.of(2001, 5, 14, 23, 39));
        assertThat(reply.receivedAt()).isNull();
        assertThat(reply.threadId()).isEqualTo(first.threadId());
        assertThat(reply.messageId()).isNotEqualTo(first.messageId());
        assertThat(messages.getAllValues().get(2)).isEqualTo(first);
    }

    @Test
    void rejectsUnknownHeadersOrMalformedQuotingBeforeImportingAnything() {
        assertThatThrownBy(() -> read("irrelevant\n1")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> read("subject,body\nFirst,Valid\nBroken,\"no end")).isInstanceOf(IOException.class);
        verifyNoInteractions(pipeline);
    }

    private SyncResult read(String contents) throws IOException {
        return csv.ingest(new ByteArrayInputStream(contents.getBytes(StandardCharsets.UTF_8)));
    }
}
