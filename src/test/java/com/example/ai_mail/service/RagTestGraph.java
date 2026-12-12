package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.IncomingEmail;
import org.neo4j.driver.Driver;
import org.neo4j.driver.EagerResult;
import org.neo4j.driver.ExecutableQuery;
import org.neo4j.driver.Record;
import org.neo4j.driver.Values;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RagTestGraph {
    final Driver driver = mock(Driver.class);
    final RagEvidenceReader reader = new RagEvidenceReader(Optional.of(driver), "mail-db", 3, 500);
    final Email email = new Email("csv:hashed-key", "tess@example.test", "Review", "Please review this.",
            LocalDateTime.of(2026, 5, 1, 10, 0));

    RagTestGraph() {
        email.updateFrom(new IncomingEmail("client's review", "conversation", "Tess", email.getSenderEmail(),
                List.of(), email.getSubject(), email.getBody(), email.getReceivedAt()));
    }

    ExecutableQuery stub(String cypher, Record... rows) {
        var query = mock(ExecutableQuery.class, RETURNS_SELF);
        var result = mock(EagerResult.class);
        when(driver.executableQuery(cypher)).thenReturn(query);
        when(query.execute()).thenReturn(result);
        when(result.records()).thenReturn(List.of(rows));
        return query;
    }

    static Record row(String section, String emailId, List<String> topics, String taskId, Map<String, Object> facts) {
        Map<String, Object> data = new HashMap<>();
        data.put("section", section);
        data.put("emailId", emailId);
        data.put("topics", topics);
        data.put("taskId", taskId);
        data.put("facts", facts);
        var row = mock(Record.class);
        when(row.get(anyString())).thenAnswer(call -> Values.value(data.get(call.getArgument(0))));
        return row;
    }
}
