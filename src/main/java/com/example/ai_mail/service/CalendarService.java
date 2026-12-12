package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.IncomingEmail;
import com.example.ai_mail.model.TriageResult.MeetingRequest;
import org.neo4j.driver.TransactionContext;
import org.neo4j.driver.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Service
public class CalendarService {
    public record Event(String title, Instant start, Instant end, String location, List<String> participants,
                        String status, boolean conflict, String googleCalendarUrl) {}
    record Slot(Instant start, Instant end) {}
    private static final Duration HALF_HOUR = Duration.ofMinutes(30);
    private final GraphSessions sessions;
    private final EmailService emails;
    private final HybridTriageService triage;

    CalendarService(GraphSessions sessions, EmailService emails, HybridTriageService triage) {
        this.sessions = sessions;
        this.emails = emails;
        this.triage = triage;
    }

    public Event proposal(long id) {
        Email email = emails.findById(id);
        try (var session = sessions.open()) {
            var fallback = fallback(session, email);
            return session.executeRead(tx -> resolve(tx, email, fallback));
        }
    }

    public Event confirm(long id, Instant expectedStart) {
        Email email = emails.findById(id);
        try (var session = sessions.open()) {
            var fallback = fallback(session, email);
            return session.executeWrite(tx -> {
                // Acquire a graph-wide write lock before reading availability, including on other app instances.
                tx.run("""
                        MERGE (c:CalendarLock {name:'mailbox'})
                        SET c.revision = coalesce(c.revision, 0) + 1
                        """).consume();
                Event event = resolve(tx, email, fallback);
                if ("CONFIRMED".equals(event.status())) return event;
                if (expectedStart != null && !expectedStart.equals(event.start())) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Availability changed. Review the new slot.");
                }
                tx.run("""
                        MERGE (e:Email {messageId:$id})
                        ON CREATE SET e.subject=$title
                        MERGE (m:Meeting {meetingId:$id})
                        SET m.status='CONFIRMED', m.proposedStart=$start, m.proposedEnd=$end,
                            m.locationOrTopic=$location, m.participants=$people
                        MERGE (e)-[:REQUESTS]->(m)
                        """, Map.of("id", email.getMessageId(), "title", event.title(), "start", event.start().toString(),
                        "end", event.end().toString(), "location", event.location(), "people", event.participants())).consume();
                return new Event(event.title(), event.start(), event.end(), event.location(), event.participants(),
                        "CONFIRMED", event.conflict(), event.googleCalendarUrl());
            });
        }
    }

    private MeetingRequest fallback(org.neo4j.driver.Session session, Email email) {
        if (email.getTriage() != null) return email.getTriage().meetingRequest();
        // Legacy mail may predate triage. Only extract when no linked event provides a time.
        boolean hasStart = session.executeRead(tx -> tx.run("""
                MATCH (:Email {messageId:$id})-[:REQUESTS]->(m:Meeting)
                WHERE m.proposedStart IS NOT NULL RETURN 1 LIMIT 1
                """, Map.of("id", email.getMessageId())).hasNext());
        if (hasStart) return null;
        return triage.triage(new IncomingEmail(email.getMessageId(), "", "", email.getSenderEmail(),
                List.of(), email.getSubject(), email.getBody(), email.getReceivedAt())).meetingRequest();
    }

    private Event resolve(TransactionContext tx, Email email, MeetingRequest fallback) {
        var linked = tx.run("""
                MATCH (:Email {messageId:$id})-[:REQUESTS]->(m:Meeting)
                RETURN m ORDER BY coalesce(m.status,'PROPOSED') = 'CONFIRMED' DESC LIMIT 1
                """, Map.of("id", email.getMessageId())).list(r -> r.get("m")).stream().findFirst();
        boolean confirmed = linked.map(m -> "CONFIRMED".equals(m.get("status").asString(""))).orElse(false);
        MeetingRequest meeting = linked.map(m -> new MeetingRequest(m.get("proposedStart").asString(null),
                m.get("proposedEnd").asString(null), m.get("participants").asList(Value::asString, List.of()),
                m.get("locationOrTopic").asString(null))).orElse(null);
        if (meeting == null || meeting.proposedStart() == null) {
            meeting = fallback;
        }
        if (meeting == null || meeting.proposedStart() == null) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "No dated meeting proposal.");
        }
        Instant start = Instant.parse(meeting.proposedStart());
        Instant end = meeting.proposedEnd() == null ? start.plus(HALF_HOUR) : Instant.parse(meeting.proposedEnd());
        if (!end.isAfter(start)) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Invalid duration.");
        Slot slot = new Slot(start, end);
        if (!confirmed) {
            var busy = tx.run("""
                    MATCH (m:Meeting) WHERE m.meetingId <> $id AND m.proposedStart IS NOT NULL
                    AND coalesce(m.status,'PROPOSED') <> 'CANCELLED'
                    WITH datetime(m.proposedStart) AS start, coalesce(datetime(m.proposedEnd),
                         datetime(m.proposedStart) + duration('PT30M')) AS end
                    WHERE end > datetime($start) WITH start,end ORDER BY start
                    RETURN toString(start) AS start, toString(end) AS end
                    """, Map.of("id", email.getMessageId(), "start", start.toString())).list(r ->
                    new Slot(Instant.parse(r.get("start").asString()), Instant.parse(r.get("end").asString())));
            slot = available(slot, busy);
        }
        String location = meeting.locationOrTopic() == null ? "" : meeting.locationOrTopic();
        return new Event(email.getSubject(), slot.start(), slot.end(), location, meeting.participants(),
                confirmed ? "CONFIRMED" : "PROPOSED", !start.equals(slot.start()),
                CalendarExport.google(email.getSubject(), location, slot, meeting.participants()));
    }

    static Slot available(Slot requested, List<Slot> sortedBusy) {
        Slot candidate = requested;
        for (Slot busy : sortedBusy) {
            if (!busy.start().isBefore(candidate.end())) break;
            if (busy.end().isAfter(candidate.start())) candidate = new Slot(busy.end(), busy.end().plus(HALF_HOUR));
        }
        return candidate;
    }
}
