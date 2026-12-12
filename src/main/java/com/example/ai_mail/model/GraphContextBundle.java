package com.example.ai_mail.model;

import java.util.List;
import java.util.Objects;

public record GraphContextBundle(String contextText, Citations citations) {
    public GraphContextBundle {
        Objects.requireNonNull(contextText);
        Objects.requireNonNull(citations);
    }

    public record Citations(List<String> emailIds, List<String> topics, List<String> taskIds) {
        public Citations {
            emailIds = List.copyOf(emailIds);
            topics = List.copyOf(topics);
            taskIds = List.copyOf(taskIds);
        }
    }
}
