package com.example.ai_mail.service;

import java.util.List;

public interface EmbeddingService {
    List<Double> embed(String text);

    default List<Double> embedQuery(String question) {
        return embed(question);
    }
}
