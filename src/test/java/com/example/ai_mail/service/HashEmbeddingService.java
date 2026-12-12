package com.example.ai_mail.service;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

// Test-classpath embedding provider, useful for exercising graph writes offline.
final class HashEmbeddingService implements EmbeddingService {
    private final int dimensions;

    HashEmbeddingService(int dimensions) {
        this.dimensions = dimensions;
    }

    @Override
    public List<Double> embed(String text) {
        double[] vector = new double[dimensions];
        for (String word : text.toLowerCase(Locale.ROOT).split("\\s+")) {
            vector[Math.floorMod(word.hashCode(), dimensions)]++;
        }
        double norm = Math.sqrt(Arrays.stream(vector).map(x -> x * x).sum());
        return Arrays.stream(vector).map(x -> x / norm).boxed().toList();
    }
}
