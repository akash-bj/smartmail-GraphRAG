package com.example.ai_mail.model;

public record EmailAnalysis(String tone, String summary, String reply) {
    public boolean isComplete() {
        return hasText(tone) && hasText(summary) && hasText(reply);
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
