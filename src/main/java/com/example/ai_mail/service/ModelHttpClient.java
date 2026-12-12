package com.example.ai_mail.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.TimeUnit;

@Component
class ModelHttpClient {
    private static final int MAX_ATTEMPTS = 3;
    private final HttpClient http;
    private final long ingestIntervalNanos;
    private long lastIngestStartNanos;

    ModelHttpClient(HttpClient http, @Value("${app.ingest.llm-delay-ms:1500}") long ingestDelayMs) {
        if (ingestDelayMs < 0) throw new IllegalArgumentException("Ingestion delay must be nonnegative.");
        this.http = http;
        this.ingestIntervalNanos = TimeUnit.MILLISECONDS.toNanos(ingestDelayMs);
        this.lastIngestStartNanos = System.nanoTime() - ingestIntervalNanos;
    }

    HttpResponse<String> send(HttpRequest request, boolean ingestion) throws IOException, InterruptedException {
        long backoffMs = 500;
        for (int attempt = 1; ; attempt++) {
            if (ingestion) awaitIngestSlot();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            boolean transientFailure = status == 429 || (status >= 500 && status <= 599);
            if (!transientFailure || attempt == MAX_ATTEMPTS) return response;
            if (ingestion && request.uri().getPath().endsWith("/chat/completions")) {
                BenchmarkTrace.first("chatTransportRetry", true);
            }
            Thread.sleep(backoffMs);
            backoffMs *= 2;
        }
    }

    // Triage and embedding requests share the same provider quota even during overlapping imports.
    private synchronized void awaitIngestSlot() throws InterruptedException {
        long elapsed = System.nanoTime() - lastIngestStartNanos;
        if (elapsed < ingestIntervalNanos) TimeUnit.NANOSECONDS.sleep(ingestIntervalNanos - elapsed);
        lastIngestStartNanos = System.nanoTime();
    }
}
