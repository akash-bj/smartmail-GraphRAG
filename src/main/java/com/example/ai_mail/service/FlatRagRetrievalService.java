package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.GraphContextBundle;
import org.springframework.stereotype.Service;

@Service
public class FlatRagRetrievalService {
    static final String SIMILAR_EMAILS = """
            MATCH (root:Email {messageId: $messageId})
            WHERE root.embedding IS NOT NULL
            CALL db.index.vector.queryNodes($index, $topK + 1, root.embedding) YIELD node, score
            WHERE node <> root
            RETURN 'Similar email' AS section, node.messageId AS emailId, [] AS topics, null AS taskId,
                   node{.subject, body: left(node.body, $maxBodyChars), receivedAt: toString(node.receivedAt),
                        similarity: score} AS facts
            ORDER BY score DESC, emailId LIMIT $topK
            """;

    private final RagEvidenceReader reader;

    public FlatRagRetrievalService(RagEvidenceReader reader) {
        this.reader = reader;
    }

    public GraphContextBundle retrieve(Email email) {
        return reader.retrieve(email, SIMILAR_EMAILS);
    }
}
