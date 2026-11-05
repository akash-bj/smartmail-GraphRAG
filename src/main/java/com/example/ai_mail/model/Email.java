package com.example.ai_mail.model;

import java.time.LocalDateTime;

public record Email(
        long id,
        String zohoMessageId,
        String senderEmail,
        String subject,
        String body,
        String tone,
        String summary,
        String reply,
        LocalDateTime createdAt) {
}
