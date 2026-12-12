package com.example.ai_mail.model;

import java.time.LocalDateTime;

public interface EmailListItem {
    Long getId();
    String getSubject();
    String getSenderEmail();
    String getSummary();
    String getTone();
    LocalDateTime getReceivedAt();
}
