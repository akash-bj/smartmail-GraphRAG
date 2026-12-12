package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.GraphContextBundle;
import org.springframework.stereotype.Service;

@Service
public class GraphRagRetrievalService {
    static final String NEIGHBORHOOD = """
            MATCH (root:Email {messageId: $messageId})
            OPTIONAL MATCH (sender:Person)-[:SENT]->(root)
            WITH root, sender, [(root)-[:MENTIONS]->(topic:Topic) | topic] AS rootTopics
            CALL (root, sender, rootTopics) {
                MATCH (sender)-[:SENT]->(mail:Email)
                WHERE mail <> root AND mail.receivedAt IS NOT NULL
                  AND (root.receivedAt IS NULL OR mail.receivedAt <= root.receivedAt)
                WITH mail ORDER BY mail.receivedAt DESC, mail.messageId LIMIT 5
                RETURN 'Sender history' AS section, mail.messageId AS emailId, [] AS topics, null AS taskId,
                       mail{.subject, .sentiment, body: left(mail.body, $maxBodyChars),
                            receivedAt: toString(mail.receivedAt)} AS facts
                UNION ALL
                MATCH (root)-[:IN_THREAD]->(thread:Thread)
                MATCH (mail:Email)-[:IN_THREAD]->(thread)
                RETURN 'Thread email' AS section, mail.messageId AS emailId,
                       [(mail)-[:MENTIONS]->(topic:Topic) | topic.name] AS topics, null AS taskId,
                       mail{.subject, body: CASE WHEN mail <> root THEN left(mail.body, $maxBodyChars) END,
                            threadId: thread.threadId, receivedAt: toString(mail.receivedAt)} AS facts
                UNION ALL
                MATCH (mail:Email)-[:HAS_TASK]->(task:ActionItem)
                WHERE task.status IN $openStatuses
                WITH root, sender, mail, task,
                     [t IN rootTopics WHERE (mail)-[:MENTIONS]->(t) | t.name] AS sharedTopics
                WHERE mail = root OR (sender)-[:SENT]->(mail) OR size(sharedTopics) > 0
                   OR toLower(task.assignee) IN [sender.email, toLower(sender.name)]
                RETURN 'Open action item' AS section, mail.messageId AS emailId, sharedTopics AS topics,
                       task.taskId AS taskId, task{.description, .status, .assignee, .dueDate} AS facts
                UNION ALL
                MATCH (mail:Email)-[:REQUESTS]->(meeting:Meeting)
                WITH root, sender, mail, meeting,
                     [t IN rootTopics WHERE (mail)-[:MENTIONS]->(t) | t.name] AS sharedTopics
                WHERE mail = root OR (sender)-[:SENT]->(mail) OR size(sharedTopics) > 0
                   OR (root)-[:IN_THREAD]->(:Thread)<-[:IN_THREAD]-(mail)
                   OR sender.email IN meeting.participants
                RETURN 'Related meeting' AS section, mail.messageId AS emailId, sharedTopics AS topics,
                       null AS taskId, meeting{.meetingId, .locationOrTopic, .participants,
                                              .proposedStart, .proposedEnd} AS facts
            }
            RETURN section, emailId, topics, taskId, facts
            ORDER BY section, facts.receivedAt, emailId, taskId
            """;

    private final RagEvidenceReader reader;

    public GraphRagRetrievalService(RagEvidenceReader reader) {
        this.reader = reader;
    }

    java.util.Map<String, StringBuilder> sources(Email email) {
        return reader.sources(email, FlatRagRetrievalService.SIMILAR_EMAILS, NEIGHBORHOOD);
    }

    public GraphContextBundle retrieve(Email email) {
        return reader.retrieve(email, FlatRagRetrievalService.SIMILAR_EMAILS, NEIGHBORHOOD);
    }
}
