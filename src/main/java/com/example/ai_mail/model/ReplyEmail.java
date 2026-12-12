package com.example.ai_mail.model;

import java.time.LocalDateTime;
import java.util.Locale;
import java.util.regex.Pattern;

/** The same source envelope is sent to both reply engines. */
public record ReplyEmail(String messageId, String senderEmail, String subject, String body,
                         LocalDateTime receivedAt, String category, int sentiment, boolean hasRequestedAction) {
    private static final Pattern INFORMATIONAL = Pattern.compile(
            "(?im)^\\s*(?:fyi\\b|for your information\\b)|\\bno (?:action|reply|response) (?:is )?(?:required|needed|necessary)\\b");
    private static final Pattern REQUEST = Pattern.compile(
            "(?i)\\?|\\b(?:please|kindly|can you|could you|would you|need you to|let me know)\\b"
                    + "|(?:^|[.!:\\n])\\s*(?:review|send|confirm|approve|update|respond|reply|schedule|share|check)\\b",
            Pattern.MULTILINE);

    public static ReplyEmail from(Email email) {
        var triage = email.getTriage();
        String category = triage == null ? "GENERAL" : triage.category();
        boolean actionable = triage != null && (!triage.actionItems().isEmpty() || triage.meetingRequest() != null
                || "MEETING".equals(category) || "URGENT".equals(category));
        String text = email.getSubject() + "\n" + email.getBody();
        boolean automated = triage != null && "REGEX".equals(triage.triageStage())
                && triage.topics().contains("Automated Alert");
        if (!"SPAM".equals(category) && !actionable && !REQUEST.matcher(text).find()
                && (automated || INFORMATIONAL.matcher(text).find())) {
            category = "FYI";
        }
        int sentiment = triage == null ? legacySentiment(email.getTone()) : triage.sentiment();
        return new ReplyEmail(email.getMessageId(), email.getSenderEmail(), email.getSubject(), email.getBody(),
                email.getReceivedAt(), category, sentiment, actionable);
    }

    private static int legacySentiment(String tone) {
        return switch (tone == null ? "" : tone.toLowerCase(Locale.ROOT)) {
            case "negative" -> -1;
            case "positive" -> 1;
            default -> 0;
        };
    }

    public String muteReason() {
        return switch (category) {
            case "SPAM" -> "Spam";
            case "FYI" -> "FYI only";
            default -> null;
        };
    }
}
