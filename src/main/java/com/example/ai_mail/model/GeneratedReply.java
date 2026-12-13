package com.example.ai_mail.model;

import com.example.ai_mail.model.GraphContextBundle.Citations;

import java.util.List;
import java.util.Objects;

public record GeneratedReply(String draftV1, String critiqueNotes, String finalReply, boolean muted,
                             String muteReason, Citations citations, List<String> agentTrace) {
    public GeneratedReply {
        Objects.requireNonNull(citations, "Missing citations");
        agentTrace = List.copyOf(agentTrace);
        if (muted) {
            if (blank(muteReason) || !blank(draftV1) || !blank(finalReply)) {
                throw new IllegalArgumentException("A muted reply requires a reason and empty reply text.");
            }
        } else if (blank(draftV1) || blank(finalReply) || blank(critiqueNotes)) {
            throw new IllegalArgumentException("The reply is missing a draft, critique or refinement.");
        }
    }

    private static final String REVIEW_NOTE = "First draft only. Check dates and details before sending.";

    public static GeneratedReply forReview(String draft, String sourceId) {
        return new GeneratedReply(draft, REVIEW_NOTE, draft, false, null,
                new Citations(List.of(sourceId), List.of(), List.of()), List.of());
    }

    public boolean isReviewRequired() {
        return REVIEW_NOTE.equals(critiqueNotes);
    }

    public static GeneratedReply muted(String reason, String sourceId) {
        return new GeneratedReply("", "", "", true, reason,
                new Citations(List.of(sourceId), List.of(), List.of()), List.of());
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
