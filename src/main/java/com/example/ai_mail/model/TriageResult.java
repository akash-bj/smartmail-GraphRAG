package com.example.ai_mail.model;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

public record TriageResult(String triageStage, String category, double confidence, int sentiment,
                           List<String> topics, List<ActionItem> actionItems, MeetingRequest meetingRequest,
                           long latencySavedMs, int llmCallsSkipped) {
    private static final Set<String> CATEGORIES = Set.of("WORK", "URGENT", "MEETING", "PERSONAL", "SPAM", "GENERAL");

    public TriageResult {
        category = required(category).toUpperCase(Locale.ROOT);
        if (!CATEGORIES.contains(category) || !Double.isFinite(confidence) || confidence < 0 || confidence > 1
                || sentiment < -1 || sentiment > 1) {
            throw new IllegalArgumentException("Invalid triage category, confidence or sentiment.");
        }
        topics = topics.stream().map(TriageResult::required).distinct().toList();
        if (actionItems.stream().anyMatch(Objects::isNull)) throw new IllegalArgumentException("Unexpected null action item.");
        actionItems = List.copyOf(actionItems);
    }

    public record ActionItem(String description, String assignee, String dueDate, String status) {
        public ActionItem {
            description = required(description);
            assignee = person(assignee);
            dueDate = optional(dueDate);
            if (dueDate != null) dueDate = LocalDate.parse(dueDate).toString();
            status = required(status).toUpperCase(Locale.ROOT);
        }
    }

    public record MeetingRequest(String proposedStart, String proposedEnd, List<String> participants,
                                 String locationOrTopic) {
        public MeetingRequest {
            proposedStart = timestamp(proposedStart);
            proposedEnd = timestamp(proposedEnd);
            participants = participants.stream().map(TriageResult::required)
                    .map(TriageResult::person).distinct().toList();
            locationOrTopic = optional(locationOrTopic);
        }

        private static String timestamp(String value) {
            String clean = optional(value);
            return clean == null ? null : OffsetDateTime.parse(clean).toInstant().toString();
        }
    }

    private static String person(String value) {
        String clean = optional(value);
        return IncomingEmail.addresses(clean).stream().findFirst().orElse(clean);
    }

    private static String required(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Expected a nonempty string.");
        return value.strip();
    }

    private static String optional(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
