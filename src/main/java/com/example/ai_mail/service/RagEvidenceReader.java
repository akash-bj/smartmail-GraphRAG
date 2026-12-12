package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.GraphContextBundle;
import org.neo4j.driver.Driver;
import org.neo4j.driver.QueryConfig;
import org.neo4j.driver.Record;
import org.neo4j.driver.RoutingControl;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
class RagEvidenceReader {
    private final Optional<Driver> driver;
    private final QueryConfig config;
    private final int topK;
    private final int maxBodyChars;

    RagEvidenceReader(Optional<Driver> driver,
                      @Value("${spring.data.neo4j.database:}") String database,
                      @Value("${app.rag.top-k:5}") int topK,
                      @Value("${nvidia.max-body-chars:6000}") int maxBodyChars) {
        this.driver = driver;
        var builder = QueryConfig.builder().withRouting(RoutingControl.READ);
        if (!database.isBlank()) builder.withDatabase(database);
        this.config = builder.build();
        if (topK < 1) throw new IllegalArgumentException("app.rag.top-k must be positive");
        this.topK = topK;
        this.maxBodyChars = Math.max(0, maxBodyChars);
    }

    GraphContextBundle retrieve(Email email, String... statements) {
        return read(email, statements).bundle();
    }

    Map<String, StringBuilder> sources(Email email, String... statements) {
        return read(email, statements).sources;
    }

    private Evidence read(Email email, String... statements) {
        var evidence = new Evidence();
        Map<String, Object> incoming = new LinkedHashMap<>();
        incoming.put("from", email.getSenderEmail());
        incoming.put("receivedAt", email.getReceivedAt() == null ? null : email.getReceivedAt().atOffset(ZoneOffset.UTC));
        incoming.put("subject", email.getSubject());
        String body = email.getBody();
        incoming.put("body", body.substring(0, Math.min(body.length(), maxBodyChars)));
        evidence.add("Incoming email", email.getMessageId(), List.of(), null, incoming);

        if (driver.isPresent()) {
            Map<String, Object> parameters = Map.of("messageId", email.getMessageId(),
                    "index", "email_embedding_index", "topK", topK, "maxBodyChars", maxBodyChars,
                    "openStatuses", List.of("PENDING", "IN_PROGRESS", "OPEN"));
            for (String statement : statements) {
                var result = driver.get().executableQuery(statement).withConfig(config)
                        .withParameters(parameters).execute();
                if (BenchmarkTrace.active() && GraphRagRetrievalService.NEIGHBORHOOD.equals(statement)) {
                    var summary = result.summary();
                    var unit = java.util.concurrent.TimeUnit.MILLISECONDS;
                    BenchmarkTrace.first("neighborhoodMs", summary.resultAvailableAfter(unit)
                            + summary.resultConsumedAfter(unit));
                }
                for (Record row : result.records()) {
                    evidence.add(row.get("section").asString(), row.get("emailId").asString(),
                            row.get("topics").asList(org.neo4j.driver.Value::asString),
                            row.get("taskId").asString(null), row.get("facts").asMap());
                }
            }
        }
        return evidence;
    }

    // Record provenance as each piece of evidence is included in the context.
    private static final class Evidence {
        private final Map<String, StringBuilder> sources = new LinkedHashMap<>();
        private final StringBuilder text = new StringBuilder();
        private final Set<String> emailIds = new LinkedHashSet<>();
        private final Set<String> topics = new LinkedHashSet<>();
        private final Set<String> taskIds = new LinkedHashSet<>();
        private final List<String> sentimentTrend = new ArrayList<>();

        void add(String section, String emailId, List<String> topicNames, String taskId, Map<String, Object> facts) {
            int start = text.length();
            emailIds.add(emailId);
            text.append(section).append(" [email ").append(emailId).append(']');
            if (!topicNames.isEmpty()) {
                topics.addAll(topicNames);
                text.append(" topics=").append(topicNames);
            }
            if (taskId != null) {
                taskIds.add(taskId);
                text.append(" [task ").append(taskId).append(']');
            }
            text.append('\n');
            facts.forEach((name, value) -> {
                if (value != null) text.append("  ").append(name).append(" = ").append(value).append('\n');
            });
            sources.computeIfAbsent(emailId, ignored -> new StringBuilder()).append(text, start, text.length());
            if (section.equals("Sender history") && facts.get("sentiment") instanceof Number sentiment) {
                sentimentTrend.add(emailId + " (" + sentiment + ")");
            }
        }

        GraphContextBundle bundle() {
            if (!sentimentTrend.isEmpty()) {
                text.append("Sender sentiment trend (oldest to newest): ")
                        .append(String.join(" → ", sentimentTrend)).append('\n');
            }
            return new GraphContextBundle(text.toString(),
                    new GraphContextBundle.Citations(List.copyOf(emailIds), List.copyOf(topics), List.copyOf(taskIds)));
        }
    }
}
