package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.repository.EmailRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Coordinates the application's three use cases: reading stored emails,
 * analyzing an email, and synchronizing Zoho messages.
 */
@Service
public class EmailService {
    private final EmailRepository repository;
    private final GeminiService gemini;
    private final ZohoService zoho;

    public EmailService(EmailRepository repository, GeminiService gemini, ZohoService zoho) {
        this.repository = repository;
        this.gemini = gemini;
        this.zoho = zoho;
    }

    public List<Email> findAll() {
        return repository.findAll();
    }

    public Email findById(long id) {
        return repository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Email not found: " + id));
    }

    public void analyzeAndStore(long id) {
        Email email = findById(id);
        var analysis = gemini.analyze(email.subject(), email.body());
        repository.saveAnalysis(id, analysis.tone(), analysis.summary(), analysis.reply());
    }

    public void sync() {
        JsonNode messages = zoho.getEmails().path("data");
        for (JsonNode message : messages) {
            String messageId = message.path("messageId").asText("");
            String folderId = message.path("folderId").asText("");
            if (messageId.isBlank()) continue;
            String body = zoho.getEmailContent(folderId, messageId);
            if (body.isBlank()) body = message.path("summary").asText("");
            repository.upsert(messageId,
                    message.path("fromAddress").asText(""),
                    message.path("subject").asText(""),
                    body);
        }
    }
}
