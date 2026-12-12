package com.example.ai_mail.service;

import com.example.ai_mail.model.IncomingEmail;
import com.example.ai_mail.model.TriageResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.neo4j.core.Neo4jClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@ConditionalOnProperty(name = "app.neo4j.enabled", havingValue = "true")
public class KnowledgeGraphService {
    // One statement replaces this message's links and removes only its obsolete extraction nodes.
    private static final String UPSERT = """
            MERGE (e:Email {messageId: $messageId})
            SET e += $email, e.embedding = $embedding
            WITH e
            CALL (e) {
                MATCH (e)-[r:SENT|SENT_TO|IN_THREAD|MENTIONS]-()
                DELETE r
            }
            CALL (e) {
                MATCH (e)-[:HAS_TASK]->(a:ActionItem)
                WHERE NOT a.taskId IN [task IN $tasks | task.taskId]
                DETACH DELETE a
            }
            CALL (e) {
                MATCH (e)-[:REQUESTS]->(m:Meeting)
                WHERE size($meetings) = 0 AND coalesce(m.status, '') <> 'CONFIRMED'
                DETACH DELETE m
            }
            MERGE (thread:Thread {threadId: $threadId})
            MERGE (e)-[:IN_THREAD]->(thread)
            FOREACH (address IN $senders |
                MERGE (p:Person {email: address})
                SET p.name = coalesce($senderName, p.name, address)
                MERGE (p)-[:SENT]->(e))
            FOREACH (address IN $recipients |
                MERGE (p:Person {email: address})
                ON CREATE SET p.name = address
                MERGE (e)-[:SENT_TO]->(p))
            FOREACH (name IN $topics |
                MERGE (t:Topic {key: toLower(name)})
                ON CREATE SET t.name = name
                MERGE (e)-[:MENTIONS]->(t))
            FOREACH (task IN $tasks |
                MERGE (a:ActionItem {taskId: task.taskId})
                SET a += task
                MERGE (e)-[:HAS_TASK]->(a))
            FOREACH (meeting IN $meetings |
                MERGE (m:Meeting {meetingId: $messageId})
                SET m += CASE WHEN m.status = 'CONFIRMED' THEN {} ELSE meeting END
                MERGE (e)-[:REQUESTS]->(m))
            """;

    private final Neo4jClient client;
    private final EmbeddingService embeddings;
    private final int maxBodyChars;

    public KnowledgeGraphService(Neo4jClient client, EmbeddingService embeddings,
                                 @Value("${nvidia.max-body-chars:6000}") int maxBodyChars) {
        this.client = client;
        this.embeddings = embeddings;
        this.maxBodyChars = Math.max(0, maxBodyChars);
    }

    // Complete the graph commit before the caller marks the JPA row indexed.
    @Transactional(transactionManager = "transactionManager", propagation = Propagation.NOT_SUPPORTED)
    public void upsert(IncomingEmail message, TriageResult triage) {
        String text = message.subject() + "\n" + message.body().substring(0, Math.min(maxBodyChars, message.body().length()));
        Map<String, Object> email = new HashMap<>();
        email.put("subject", message.subject());
        email.put("body", message.body());
        email.put("receivedAt", message.receivedAt() == null ? null : message.receivedAt().atOffset(ZoneOffset.UTC));
        email.put("triageStage", triage.triageStage());
        email.put("category", triage.category());
        email.put("confidence", triage.confidence());
        email.put("sentiment", triage.sentiment());
        email.put("latencySavedMs", triage.latencySavedMs());
        email.put("llmCallsSkipped", triage.llmCallsSkipped());

        Map<String, Object> parameters = new HashMap<>();
        parameters.put("messageId", message.messageId());
        parameters.put("threadId", message.threadId());
        parameters.put("email", email);
        parameters.put("embedding", embeddings.embed(text));
        parameters.put("senderName", message.senderName().isEmpty() ? null : message.senderName());
        parameters.put("senders", message.senderEmail().isEmpty() ? List.of() : List.of(message.senderEmail()));
        parameters.put("recipients", message.recipientEmails());
        parameters.put("topics", triage.topics());
        parameters.put("tasks", taskProperties(message.messageId(), triage.actionItems()));
        parameters.put("meetings", meetingProperties(triage.meetingRequest()));
        client.query(UPSERT).bindAll(parameters).run();
    }

    private static List<Map<String, Object>> taskProperties(String messageId, List<TriageResult.ActionItem> tasks) {
        List<Map<String, Object>> result = new ArrayList<>(tasks.size());
        for (var task : tasks) {
            Map<String, Object> properties = new HashMap<>();
            properties.put("taskId", messageId + "#" + result.size());
            properties.put("description", task.description());
            properties.put("assignee", task.assignee());
            properties.put("dueDate", task.dueDate());
            properties.put("status", task.status());
            result.add(properties);
        }
        return result;
    }

    private static List<Map<String, Object>> meetingProperties(TriageResult.MeetingRequest meeting) {
        if (meeting == null) {
            return List.of();
        }
        Map<String, Object> properties = new HashMap<>();
        properties.put("proposedStart", meeting.proposedStart());
        properties.put("proposedEnd", meeting.proposedEnd());
        properties.put("participants", meeting.participants());
        properties.put("locationOrTopic", meeting.locationOrTopic());
        return List.of(properties);
    }
}
