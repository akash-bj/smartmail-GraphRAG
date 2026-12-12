package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.EmailListItem;
import com.example.ai_mail.model.IncomingEmail;
import com.example.ai_mail.repository.EmailRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

@Service
public class EmailService {
    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final EmailRepository repository;
    private final NvidiaService nvidia;
    private final ZohoService zoho;

    private final EmailIngestionService ingestion;

    public EmailService(EmailRepository repository, NvidiaService nvidia, ZohoService zoho,
                        EmailIngestionService ingestion) {
        this.repository = repository;
        this.nvidia = nvidia;
        this.zoho = zoho;
        this.ingestion = ingestion;
    }

    public Page<EmailListItem> findAll(Pageable pageable) {
        return repository.findAllForList(pageable);
    }

    public Email findById(long id) {
        return repository.findById(id)
                .orElseThrow(() -> new EmailNotFoundException(id));
    }

    @Transactional
    public void analyzeAndStore(long id) {
        Email email = findById(id);
        var analysis = nvidia.analyze(email.getSubject(), email.getBody());
        email.setAnalysis(analysis.tone(), analysis.summary(), analysis.reply());
        repository.save(email);
    }

    // Manual and scheduled syncs share a single mailbox and ingestion pipeline.
    public synchronized SyncResult sync() {
        JsonNode messages = zoho.getEmails().path("data");
        var counts = new SyncResult.Counter();

        for (JsonNode message : messages) {
            String messageId = message.path("messageId").asText("");
            try {
                if (messageId.isBlank()) {
                    throw new IllegalArgumentException("Zoho message has no messageId.");
                }

                String folderId = message.path("folderId").asText("");
                String body = zoho.getEmailContent(folderId, messageId);
                if (body.isBlank()) {
                    body = message.path("summary").asText("");
                }
                String sender = message.path("fromAddress").asText("");
                String subject = message.path("subject").asText("");
                LocalDateTime receivedAt = parseReceivedTime(message.path("receivedTime").asText(""));

                String senderName = message.path("sender").asText(message.path("senderName").asText(""));
                List<String> recipients = List.of(message.path("toAddress").asText(""),
                        message.path("ccAddress").asText(""));
                var incoming = new IncomingEmail(messageId, message.path("threadId").asText(""),
                        senderName, sender, recipients, subject, body, receivedAt);
                counts.add(ingestion.ingest(EmailIngestionService.Source.ZOHO, incoming));
            } catch (Exception exception) {
                log.warn("Failed to sync Zoho message {}", messageId.isBlank() ? "<missing id>" : messageId,
                        exception);
                counts.add(EmailIngestionService.Outcome.FAILED);
            }
        }
        return counts.result();
    }

    private static LocalDateTime parseReceivedTime(String epochMillis) {
        if (epochMillis == null || epochMillis.isBlank()) {
            return null;
        }
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(Long.parseLong(epochMillis)), ZoneOffset.UTC);
    }
}
