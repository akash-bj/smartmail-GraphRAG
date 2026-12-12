package com.example.ai_mail.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.zoho.poll-enabled", havingValue = "true", matchIfMissing = true)
class ZohoPoller {
    private static final Logger log = LoggerFactory.getLogger(ZohoPoller.class);
    private final ZohoService zoho;
    private final EmailService emails;

    ZohoPoller(ZohoService zoho, EmailService emails) {
        this.zoho = zoho;
        this.emails = emails;
    }

    @Scheduled(fixedDelayString = "${app.zoho.poll-interval-ms:120000}")
    void poll() {
        if (!zoho.hasSyncCredentials()) return;
        try {
            SyncResult result = emails.sync();
            log.info("Zoho poll imported {}, updated {}, failed {}.", result.imported(), result.updated(), result.failed());
        } catch (RuntimeException exception) {
            log.warn("Zoho poll failed. The next poll will retry.", exception);
        }
    }
}
