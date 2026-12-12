package com.example.ai_mail.service;

import com.example.ai_mail.model.IncomingEmail;
import com.example.ai_mail.model.TriageResult;
import com.example.ai_mail.model.TriageResult.MeetingRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class HybridTriageService {
    private static final Pattern SPAM = Pattern.compile(
            "(?i)\\b(claim your (?:cash |free )?prize|you(?:'ve| have)? won (?:a (?:prize|gift card|free trip)|the lottery|(?:our |the )?jackpot|cash)|"
                    + "guaranteed lottery winnings|click here to claim your reward)\\b");
    private static final Pattern AUTOMATED = Pattern.compile(
            "(?i)\\b(this is an automated (?:notification|alert|message)|automatically generated message|"
                    + "delivery status notification|undeliverable:|automated (?:build|system) alert)\\b");
    private static final Pattern ALERT_SENDER = Pattern.compile(
            "(?i)^(?:no[._-]?reply|notifications?|alerts?|mailer-daemon)@");
    private static final Pattern ALERT_SUBJECT = Pattern.compile(
            "(?i)\\b(alert|notification|digest|delivery failure|build (?:failed|passed)|status update)\\b");
    private static final Pattern INVITE_SUBJECT = Pattern.compile(
            "(?i)^\\s*(?:invitation|calendar invit(?:e|ation)|meeting invit(?:e|ation))\\s*:");
    private static final Pattern CALENDAR_EVENT = Pattern.compile(
            "(?ims)^BEGIN:VEVENT\\s*$\\n(.*?)^END:VEVENT\\s*$");
    private static final Pattern ATTENDEE = Pattern.compile("(?im)^ATTENDEE(?:;[^\\n]*)?:mailto:([^\\s]+)$");
    private static final Pattern DATE_FIELD = Pattern.compile(
            "(?im)^(DTSTART|DTEND)(?:;TZID=([^;:\\n]+))?:([0-9]{8}T[0-9]{6})(Z?)$");
    private static final DateTimeFormatter CALENDAR_DATE = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss");

    private final TriageProvider provider;
    private final long initialBaselineMs;
    private final AtomicLong observedLatencyMs = new AtomicLong(-1);

    public HybridTriageService(TriageProvider provider,
                               @Value("${app.triage.baseline-latency-ms:1000}") long initialBaselineMs) {
        this.provider = provider;
        this.initialBaselineMs = Math.max(0, initialBaselineMs);
    }

    public TriageResult triage(IncomingEmail email) {
        long start = System.nanoTime();
        String subject = email.subject();
        String body = email.body();
        if (SPAM.matcher(subject).find() || SPAM.matcher(body).lookingAt()) {
            return rule("SPAM", List.of(), null, start);
        }
        // Parse the event before considering automated sender addresses used by calendar systems.
        if (body.contains("BEGIN:VEVENT") || INVITE_SUBJECT.matcher(subject).find()) {
            String unfolded = body.replace("\r\n", "\n").replaceAll("\n[ \\t]", "");
            Matcher event = CALENDAR_EVENT.matcher(unfolded);
            if (event.find() && !unfolded.contains("METHOD:CANCEL") && !unfolded.contains("METHOD:REPLY")) {
                String details = event.group(1).strip();
                MeetingRequest meeting = calendarMeeting(email, details);
                if (meeting != null) {
                    String topic = property(details, "SUMMARY");
                    if (topic == null) topic = subject;
                    return rule("MEETING", topic.isBlank() ? List.of() : List.of(topic), meeting, start);
                }
            } else if (body.isBlank() && INVITE_SUBJECT.matcher(subject).find()) {
                String topic = INVITE_SUBJECT.matcher(subject).replaceFirst("").strip();
                if (topic.isEmpty()) topic = subject;
                var people = new LinkedHashSet<>(email.recipientEmails());
                if (!email.senderEmail().isBlank()) people.add(email.senderEmail());
                return rule("MEETING", List.of(topic), new MeetingRequest(null, null, List.copyOf(people), topic), start);
            }
            // Free-form invitation times, recurrence and unsupported zones need interpretation.
        } else if (AUTOMATED.matcher(subject).find() || AUTOMATED.matcher(body).find()
                || (ALERT_SENDER.matcher(email.senderEmail()).find() && ALERT_SUBJECT.matcher(subject).find())) {
            return rule("GENERAL", List.of("Automated Alert"), null, start);
        }

        TriageResult extracted = provider.extract(email);
        long elapsedMs = elapsed(start);
        observedLatencyMs.updateAndGet(previous -> previous < 0 ? elapsedMs : (7 * previous + elapsedMs) / 8);
        return extracted;
    }

    private TriageResult rule(String category, List<String> topics, MeetingRequest meeting, long start) {
        long estimate = observedLatencyMs.get();
        if (estimate < 0) estimate = initialBaselineMs;
        return new TriageResult("REGEX", category, 0.99, 0, topics, List.of(), meeting,
                Math.max(0, estimate - elapsed(start)), 1);
    }

    private static long elapsed(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private static MeetingRequest calendarMeeting(IncomingEmail email, String details) {
        if (details.contains("RRULE:") || details.contains("STATUS:CANCELLED")) return null;
        String start = null;
        String end = null;
        Matcher dates = DATE_FIELD.matcher(details);
        try {
            while (dates.find()) {
                ZoneId zone = dates.group(4).equalsIgnoreCase("Z") ? ZoneOffset.UTC
                        : dates.group(2) == null ? null : ZoneId.of(dates.group(2));
                if (zone == null) return null;
                String instant = LocalDateTime.parse(dates.group(3), CALENDAR_DATE).atZone(zone).toInstant().toString();
                if (dates.group(1).equalsIgnoreCase("DTSTART")) start = instant;
                else end = instant;
            }
        } catch (DateTimeException invalidDate) {
            return null;
        }
        if (start == null || end == null) return null;
        LinkedHashSet<String> participants = new LinkedHashSet<>();
        String organizer = property(details, "ORGANIZER");
        if (organizer != null) participants.add(organizer.replaceFirst("(?i)^mailto:", ""));
        else if (!email.senderEmail().isBlank()) participants.add(email.senderEmail());
        Matcher attendee = ATTENDEE.matcher(details);
        if (attendee.find()) {
            do {
                participants.add(attendee.group(1));
            } while (attendee.find());
        } else {
            participants.addAll(email.recipientEmails());
        }
        String location = property(details, "LOCATION");
        String summary = property(details, "SUMMARY");
        return new MeetingRequest(start, end, List.copyOf(participants),
                location != null ? location : summary != null ? summary : email.subject());
    }

    private static String property(String event, String name) {
        Matcher field = Pattern.compile("(?im)^" + name + "(?:;[^:\\n]*)?:(.+)$").matcher(event);
        return field.find() ? field.group(1).strip() : null;
    }
}
