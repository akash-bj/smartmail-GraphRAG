package com.example.ai_mail.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Entity
@DynamicUpdate
@Table(name = "emails")
public class Email {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "zoho_message_id", nullable = false, unique = true, length = 100)
    private String zohoMessageId;

    @Column(name = "sender_email", nullable = false, length = 320)
    private String senderEmail;

    @Column(nullable = false, length = 1000)
    private String subject;

    @Column(nullable = false, columnDefinition = "MEDIUMTEXT")
    private String body;

    @Column(length = 20)
    private String tone;

    @Column(columnDefinition = "TEXT")
    private String summary;

    @Column(columnDefinition = "TEXT")
    private String reply;

    @Column(name = "received_at")
    private LocalDateTime receivedAt;

    public record Envelope(String messageId, String threadId, String senderName, List<String> recipientEmails) {}

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "ingest_envelope", columnDefinition = "json")
    private Envelope envelope;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "triage_json", columnDefinition = "json")
    private TriageResult triage;

    @Column(name = "graph_indexed", nullable = false)
    private boolean graphIndexed;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected Email() {
    }

    public Email(String zohoMessageId, String senderEmail, String subject, String body,
                 LocalDateTime receivedAt) {
        this.zohoMessageId = zohoMessageId;
        this.senderEmail = senderEmail;
        this.subject = subject;
        this.body = body;
        this.receivedAt = receivedAt;
    }

    public void setAnalysis(String tone, String summary, String reply) {
        this.tone = tone;
        this.summary = summary;
        this.reply = reply;
    }

    public void updateFromSync(String sender, String subject, String body, LocalDateTime receivedAt) {
        boolean bodyChanged = !java.util.Objects.equals(this.body, body);
        this.senderEmail = sender;
        this.subject = subject;
        this.body = body;
        this.receivedAt = receivedAt;
        if (bodyChanged) {
            setAnalysis(null, null, null);
        }
    }

    public void updateFrom(IncomingEmail message) {
        Envelope incoming = new Envelope(message.messageId(), message.threadId(), message.senderName(),
                message.recipientEmails());
        if (!Objects.equals(envelope, incoming) || !Objects.equals(subject, message.subject())
                || !Objects.equals(body, message.body()) || !Objects.equals(senderEmail, message.senderEmail())
                || !Objects.equals(receivedAt, message.receivedAt())) {
            triage = null;
            graphIndexed = false;
        }
        envelope = incoming;
        updateFromSync(message.senderEmail(), message.subject(), message.body(), message.receivedAt());
    }

    public IncomingEmail incoming() {
        return new IncomingEmail(envelope.messageId(), envelope.threadId(), envelope.senderName(), senderEmail,
                envelope.recipientEmails(), subject, body, receivedAt);
    }

    public TriageResult getTriage() { return triage; }
    public void setTriage(TriageResult triage) { this.triage = triage; }
    public boolean isGraphIndexed() { return graphIndexed; }
    public void markGraphIndexed() { graphIndexed = true; }

    public boolean isAnalyzed() {
        return hasText(tone) && hasText(summary) && hasText(reply);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    public Long getId() { return id; }
    public String getZohoMessageId() { return zohoMessageId; }
    /** Phase 1 qualifies Zoho graph IDs and preserves the original CSV message ID in the envelope. */
    public String getMessageId() { return envelope == null ? "zoho:" + zohoMessageId : envelope.messageId(); }
    public String getSenderEmail() { return senderEmail; }
    public String getSubject() { return subject; }
    public String getBody() { return body; }
    public String getTone() { return tone; }
    public String getSummary() { return summary; }
    public String getReply() { return reply; }
    public LocalDateTime getReceivedAt() { return receivedAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
