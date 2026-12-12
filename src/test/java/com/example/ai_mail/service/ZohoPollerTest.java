package com.example.ai_mail.service;

import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class ZohoPollerTest {
    private final ZohoService zoho = mock(ZohoService.class);
    private final EmailService emails = mock(EmailService.class);
    private final ZohoPoller poller = new ZohoPoller(zoho, emails);

    @Test
    void skipsPollingUntilZohoIsConfigured() {
        poller.poll();
        verifyNoInteractions(emails);
    }

    @Test
    void reusesMailboxPipelineAndRecoversAtTheNextPoll() {
        when(zoho.hasSyncCredentials()).thenReturn(true);
        when(emails.sync()).thenThrow(new IllegalStateException("temporary error")).thenReturn(new SyncResult(1, 0, 0));
        poller.poll();
        poller.poll();
        verify(emails, times(2)).sync();
    }
}
