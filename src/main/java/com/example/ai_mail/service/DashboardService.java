package com.example.ai_mail.service;

import org.neo4j.driver.TransactionContext;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class DashboardService {
    private final GraphSessions sessions;
    DashboardService(GraphSessions sessions) { this.sessions = sessions; }

    public Map<String,List<Map<String,Object>>> overview() {
        try (var session = sessions.open()) {
            return session.executeRead(tx -> {
                var nodes = tx.run("""
                        MATCH (n) WHERE n:Email OR n:Person OR n:Topic OR n:ActionItem OR n:Meeting
                        RETURN elementId(n) AS id, head(labels(n)) AS type,
                               coalesce(n.subject,n.name,n.description,n.locationOrTopic,n.email,n.meetingId) AS label,
                               n{.messageId,.meetingId,.key,.email,.name,.category,.sentiment,.taskId,.description,.assignee,
                                 .dueDate,.status,.locationOrTopic,.participants,.proposedStart,.proposedEnd,
                                 receivedAt:toString(n.receivedAt)} AS properties
                        ORDER BY type, id
                        """).list(r -> r.asMap());
                var edges = tx.run("""
                        MATCH (a)-[r:SENT|SENT_TO|MENTIONS|HAS_TASK|REQUESTS]->(b)
                        RETURN elementId(a) AS from, elementId(b) AS to, type(r) AS label
                        """).list(r -> r.asMap());
                return Map.of("nodes", nodes, "edges", edges);
            });
        }
    }

    public Map<String, Map<String,Long>> summary() {
        try (var session = sessions.open()) {
            return session.executeRead(tx -> Map.of(
                    "categories", counts(tx, "MATCH (e:Email) RETURN coalesce(e.category,'Unknown') AS label, count(*) AS total"),
                    "sentiment", counts(tx, """
                            MATCH (e:Email) RETURN CASE e.sentiment WHEN 1 THEN 'Positive' WHEN -1 THEN 'Negative'
                            WHEN 0 THEN 'Neutral' ELSE 'Unknown' END AS label, count(*) AS total
                            """),
                    "actionItems", counts(tx, """
                            MATCH (a:ActionItem) WHERE a.status IN ['OPEN','PENDING','IN_PROGRESS','COMPLETED','DONE','CLOSED']
                            RETURN CASE WHEN a.status IN ['COMPLETED','DONE','CLOSED']
                            THEN 'Completed' ELSE 'Pending' END AS label, count(*) AS total
                            """)));
        }
    }

    private Map<String,Long> counts(TransactionContext tx, String query) {
        var counts = new TreeMap<String,Long>();
        tx.run(query).forEachRemaining(r -> counts.put(r.get("label").asString(), r.get("total").asLong()));
        return counts;
    }
}
