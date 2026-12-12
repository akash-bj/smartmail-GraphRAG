package com.example.ai_mail.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public record IncomingEmail(String messageId, String threadId, String senderName, String senderEmail,
                            List<String> recipientEmails, String subject, String body, LocalDateTime receivedAt) {
    private static final Pattern ADDRESS = Pattern.compile("[^\\s,;<>\\[\\]\"()@:]+@[^\\s,;<>\\[\\]\"()@:]+");
    private static final Pattern REPLY_PREFIX = Pattern.compile("(?i)^(?:(?:re|fw|fwd):\\s*)+");

    public IncomingEmail {
        senderName = clean(senderName);
        senderEmail = addresses(senderEmail).stream().findFirst().orElse("");
        recipientEmails = recipientEmails.stream().flatMap(value -> addresses(value).stream()).distinct().toList();
        subject = clean(subject);
        body = clean(body);
        messageId = clean(messageId);
        if (messageId.isEmpty()) {
            messageId = "generated-" + digest(String.join("\u0000", senderName, senderEmail,
                    String.join(",", recipientEmails), subject, body, String.valueOf(receivedAt), clean(threadId)));
        }
        threadId = clean(threadId);
        if (threadId.isEmpty()) {
            String baseSubject = REPLY_PREFIX.matcher(subject).replaceFirst("").strip().toLowerCase(Locale.ROOT);
            threadId = baseSubject.isEmpty() ? messageId : "subject-" + digest(baseSubject);
        }
        if (subject.isEmpty()) subject = "(no subject)";
    }

    public static List<String> addresses(String value) {
        return ADDRESS.matcher(clean(value)).results()
                .map(match -> match.group().toLowerCase(Locale.ROOT)).distinct().toList();
    }

    public static String digest(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }
}
