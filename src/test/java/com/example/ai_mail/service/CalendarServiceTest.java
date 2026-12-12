package com.example.ai_mail.service;

import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class CalendarServiceTest {
    private final Instant start = Instant.parse("2026-05-01T12:00:00Z");

    private CalendarService.Slot slot(long from, long to) {
        return new CalendarService.Slot(start.plusSeconds(from * 60), start.plusSeconds(to * 60));
    }

    @Test void findsFirstThirtyMinuteGapAcrossChainedConflicts() {
        assertThat(CalendarService.available(slot(0, 60), List.of(slot(-30,0), slot(10,20),
                slot(15,25), slot(50,90), slot(120,180)))).isEqualTo(slot(90,120));
        assertThat(CalendarService.available(slot(0, 60), List.of(slot(-30,0), slot(60,90)))).isEqualTo(slot(0,60));
    }

    @Test void foldsByUtf8OctetsAndEscapesNewlines() {
        var event = new CalendarService.Event("☕".repeat(40) + "\r\nInjected", start, start.plusSeconds(1800),
                "HQ; West", List.of(), "PROPOSED", false, "");
        var ics = CalendarExport.ics(42, event);
        assertThat(ics.split("\r\n")).allMatch(line -> line.getBytes(StandardCharsets.UTF_8).length <= 75);
        assertThat(ics.replace("\r\n ", "")).contains("☕".repeat(40) + "\\nInjected", "STATUS:TENTATIVE",
                "LOCATION:HQ\\; West").endsWith("END:VCALENDAR\r\n");
    }
}
