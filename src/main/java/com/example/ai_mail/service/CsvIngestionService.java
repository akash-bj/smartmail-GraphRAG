package com.example.ai_mail.service;

import com.example.ai_mail.model.IncomingEmail;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PushbackReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class CsvIngestionService {
    private static final Logger log = LoggerFactory.getLogger(CsvIngestionService.class);
    private static final CSVFormat FORMAT = CSVFormat.DEFAULT.builder()
            .setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).get();
    private final EmailIngestionService ingestion;

    public CsvIngestionService(EmailIngestionService ingestion) {
        this.ingestion = ingestion;
    }

    public SyncResult ingest(InputStream input) throws IOException {
        try (var reader = new PushbackReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            int first = reader.read();
            if (first != -1 && first != '\ufeff') reader.unread(first);
            try (var parser = FORMAT.parse(reader)) {
                Map<String, Integer> columns = new HashMap<>();
                parser.getHeaderMap().forEach((k, v) ->
                        columns.put(k.strip().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_'), v));
                if (List.of("subject", "title", "body", "content", "text", "message_body").stream()
                        .noneMatch(columns::containsKey)) {
                    throw new IllegalArgumentException("The CSV needs a subject or body column.");
                }
                // Validate CSV quoting before any rows can be committed.
                List<CSVRecord> rows = parser.getRecords();
                var counts = new SyncResult.Counter();
                for (CSVRecord row : rows) {
                    try {
                        IncomingEmail email = parse(row, columns);
                        counts.add(ingestion.ingest(EmailIngestionService.Source.CSV, email));
                    } catch (RuntimeException exception) {
                        log.warn("CSV ingestion failed at record {}", row.getRecordNumber(), exception);
                        counts.add(EmailIngestionService.Outcome.FAILED);
                    }
                }
                return counts.result();
            } catch (UncheckedIOException exception) {
                throw exception.getCause();
            }
        }
    }

    private static IncomingEmail parse(CSVRecord row, Map<String, Integer> columns) {
        String subject = field(row, columns, "subject", "title");
        String body = field(row, columns, "body", "content", "text", "message_body");
        if (subject.isBlank() && body.isBlank()) throw new IllegalArgumentException("Empty message.");
        String from = field(row, columns, "sender_email", "from_address", "from", "sender");
        String name = field(row, columns, "sender_name", "from_name", "x_from");
        if (name.isBlank() && from.contains("<")) {
            name = from.substring(0, from.indexOf('<')).replace("\"", "").strip();
        }
        return new IncomingEmail(field(row, columns, "message_id", "messageid", "id"),
                field(row, columns, "thread_id", "threadid", "conversation_id"), name, from,
                List.of(field(row, columns, "recipient_emails", "to", "to_address", "recipients"),
                        field(row, columns, "cc", "cc_address")), subject, body,
                timestamp(field(row, columns, "timestamp", "date", "received_at", "received_time")));
    }

    private static String field(CSVRecord row, Map<String, Integer> columns, String... names) {
        for (String name : names) {
            Integer index = columns.get(name);
            if (index != null && index < row.size() && !row.get(index).isBlank()) return row.get(index).strip();
        }
        return "";
    }

    private static LocalDateTime timestamp(String value) {
        if (value.isBlank()) return null;
        if (value.matches("-?\\d{10}|-?\\d{13}")) {
            long number = Long.parseLong(value);
            Instant instant = value.replace("-", "").length() == 10
                    ? Instant.ofEpochSecond(number) : Instant.ofEpochMilli(number);
            return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
        }
        String iso = value.replace(' ', 'T');
        try {
            return OffsetDateTime.parse(iso).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            // Local timestamps in exports are interpreted as UTC.
        }
        try {
            return LocalDateTime.parse(iso);
        } catch (DateTimeParseException ignored) {
            // Enron exports often contain RFC 1123 dates with a trailing zone abbreviation.
        }
        try {
            String rfcDate = value.replaceFirst("\\s*\\([^()]+\\)$", "");
            return ZonedDateTime.parse(rfcDate, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            return null;
        }
    }
}
