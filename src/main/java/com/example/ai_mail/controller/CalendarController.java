package com.example.ai_mail.controller;

import com.example.ai_mail.service.CalendarExport;
import com.example.ai_mail.service.CalendarService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api/emails/{id}")
public class CalendarController {
    private final CalendarService calendar;

    CalendarController(CalendarService calendar) { this.calendar = calendar; }

    @GetMapping("/meeting-proposal")
    public CalendarService.Event proposal(@PathVariable long id) { return calendar.proposal(id); }

    @PostMapping("/schedule")
    public CalendarService.Event schedule(@PathVariable long id, @RequestParam(required=false) Instant expectedStart) {
        return calendar.confirm(id, expectedStart);
    }

    @GetMapping(value="/calendar.ics", produces="text/calendar;charset=UTF-8")
    public ResponseEntity<String> download(@PathVariable long id) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"meeting-" + id + ".ics\"")
                .body(CalendarExport.ics(id, calendar.proposal(id)));
    }
}
