package com.example.ai_mail.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public final class CalendarExport {
    private CalendarExport() {}
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'")
            .withZone(ZoneOffset.UTC);

    static String google(String title, String location, CalendarService.Slot slot, List<String> people) {
        return "https://calendar.google.com/calendar/render?action=TEMPLATE&text=" + encode(title)
                + "&dates=" + UTC.format(slot.start()) + "/" + UTC.format(slot.end())
                + "&location=" + encode(location) + "&add=" + encode(String.join(",", addresses(people)));
    }

    private static List<String> addresses(List<String> people) {
        return people.stream().filter(p -> p.matches("[A-Za-z0-9._+%-]+@[A-Za-z0-9.-]+")).toList();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    public static String ics(long id, CalendarService.Event event) {
        var lines = new ArrayList<>(List.of("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//GraphSCRIBE//Mail//EN",
                "BEGIN:VEVENT", "UID:mail-" + id + "@graphscribe", "DTSTAMP:" + UTC.format(Instant.now()),
                "DTSTART:" + UTC.format(event.start()), "DTEND:" + UTC.format(event.end()),
                "SUMMARY:" + escape(event.title()), "LOCATION:" + escape(event.location()),
                "STATUS:" + ("CONFIRMED".equals(event.status()) ? "CONFIRMED" : "TENTATIVE")));
        addresses(event.participants()).forEach(p -> lines.add("ATTENDEE:mailto:" + p));
        lines.addAll(List.of("END:VEVENT", "END:VCALENDAR"));
        StringBuilder output = new StringBuilder();
        for (String line : lines) {
            int bytes = 0;
            for (int offset = 0; offset < line.length();) {
                int cp = line.codePointAt(offset);
                int size = Character.toString(cp).getBytes(StandardCharsets.UTF_8).length;
                if (bytes + size > 75) {
                    output.append("\r\n ");
                    bytes = 1;
                }
                output.appendCodePoint(cp);
                bytes += size;
                offset += Character.charCount(cp);
            }
            output.append("\r\n");
        }
        return output.toString();
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,")
                .replaceAll("\\r\\n|[\\r\\n]", "\\\\n").replaceAll("[\\p{Cntrl}&&[^\\t]]", "");
    }
}
