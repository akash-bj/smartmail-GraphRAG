package com.example.ai_mail.controller;

import com.example.ai_mail.service.GraphChatService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class ChatController {
    public record Question(String question, Long emailId) {}
    private final GraphChatService chat;
    ChatController(GraphChatService chat) { this.chat = chat; }

    @PostMapping("/api/chat")
    public GraphChatService.Answer ask(@RequestBody Question request) {
        if (request.question() == null || request.question().isBlank() || request.question().length() > 4000
                || request.emailId() != null && request.emailId() < 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a question and a valid email ID.");
        }
        return chat.ask(request.question().strip(), request.emailId());
    }
}
