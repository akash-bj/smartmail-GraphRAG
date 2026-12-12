package com.example.ai_mail.controller;

import com.example.ai_mail.service.BenchmarkTrace;
import com.example.ai_mail.model.GeneratedReply;
import com.example.ai_mail.model.GraphContextBundle;
import com.example.ai_mail.service.CrewAiClientService;
import com.example.ai_mail.service.EmailService;
import com.example.ai_mail.service.GraphRagRetrievalService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/emails/{id}")
public class ReplyController {
    private final EmailService emails;
    private final GraphRagRetrievalService graph;
    private final CrewAiClientService replies;

    public ReplyController(EmailService emails, GraphRagRetrievalService graph, CrewAiClientService replies) {
        this.emails = emails;
        this.graph = graph;
        this.replies = replies;
    }

    @GetMapping(value = "/graph-context", params = "benchmark=true")
    public java.util.Map<String, Object> benchmarkContext(@PathVariable long id) {
        var email = emails.findById(positive(id));
        var trace = BenchmarkTrace.capture(() -> graph.retrieve(email));
        trace.put("email", com.example.ai_mail.model.ReplyEmail.from(email));
        return trace;
    }

    @GetMapping("/graph-context")
    public GraphContextBundle context(@PathVariable long id) {
        return graph.retrieve(emails.findById(positive(id)));
    }

    @PostMapping("/generate-reply")
    public GeneratedReply generate(@PathVariable long id,
                                   @RequestParam(defaultValue = "graphrag") String mode,
                                   @RequestParam(defaultValue = "true") String useCrewAi) {
        CrewAiClientService.Mode selected = switch (mode) {
            case "graphrag" -> CrewAiClientService.Mode.GRAPHRAG;
            case "flatrag" -> CrewAiClientService.Mode.FLATRAG;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "mode must be graphrag or flatrag");
        };
        if (!"true".equalsIgnoreCase(useCrewAi) && !"false".equalsIgnoreCase(useCrewAi)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "useCrewAi must be true or false");
        }
        return replies.generate(emails.findById(positive(id)), selected, Boolean.parseBoolean(useCrewAi));
    }

    private static long positive(long id) {
        if (id < 1) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "id must be positive");
        return id;
    }
}
