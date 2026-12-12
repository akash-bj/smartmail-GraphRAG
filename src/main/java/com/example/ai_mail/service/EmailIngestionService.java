package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.IncomingEmail;
import com.example.ai_mail.repository.EmailRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.Optional;

@Service
public class EmailIngestionService {
    public enum Source { CSV, ZOHO }
    public enum Outcome { IMPORTED, UPDATED, FAILED }

    private static final Logger log = LoggerFactory.getLogger(EmailIngestionService.class);
    private final EmailRepository repository;
    private final HybridTriageService triage;
    private final Optional<KnowledgeGraphService> graph;
    private final TransactionTemplate transaction;

    public EmailIngestionService(EmailRepository repository, HybridTriageService triage,
                                 Optional<KnowledgeGraphService> graph, PlatformTransactionManager transactions) {
        this.repository = repository;
        this.triage = triage;
        this.graph = graph;
        this.transaction = new TransactionTemplate(transactions);
    }

    public Outcome ingest(Source source, IncomingEmail message) {
        String key = source == Source.CSV ? "csv:" + IncomingEmail.digest(message.messageId()) : message.messageId();
        IncomingEmail normalized = new IncomingEmail(qualified(source, message.messageId()),
                qualified(source, message.threadId()), message.senderName(), message.senderEmail(),
                message.recipientEmails(), message.subject(), message.body(), message.receivedAt());
        Outcome result = Objects.requireNonNull(transaction.execute(status -> store(key, normalized)));
        if (result != Outcome.FAILED && graph.isPresent()) {
            // Commit the raw message and extraction before attempting the remote write.
            // A later import can replay a pending projection without repeating triage.
            transaction.executeWithoutResult(status -> {
                Email email = repository.findByZohoMessageId(key).orElseThrow();
                if (!email.isGraphIndexed() && email.getTriage() != null) {
                    graph.get().upsert(email.incoming(), email.getTriage());
                    email.markGraphIndexed();
                }
            });
        }
        return result;
    }

    private Outcome store(String key, IncomingEmail message) {
        var existing = repository.findByZohoMessageId(key);
        Email email = existing.orElseGet(() -> new Email(key, message.senderEmail(), message.subject(),
                message.body(), message.receivedAt()));
        email.updateFrom(message);
        Outcome outcome = existing.isPresent() ? Outcome.UPDATED : Outcome.IMPORTED;
        if (email.getTriage() == null) {
            try {
                email.setTriage(Objects.requireNonNull(triage.triage(message)));
            } catch (RuntimeException exception) {
                log.warn("Triage failed for message {}. Its source data will be retained.", key, exception);
                outcome = Outcome.FAILED;
            }
        }
        var saved = repository.save(email);
        if (BenchmarkTrace.active()) BenchmarkTrace.first("emailId", saved.getId());
        return outcome;
    }

    private static String qualified(Source source, String id) {
        if (source == Source.ZOHO) return "zoho:" + id;
        return id.startsWith("zoho:") || id.startsWith("csv:") ? "csv:" + id : id;
    }
}
