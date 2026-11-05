package com.example.ai_mail.service;

import com.example.ai_mail.model.EmailAnalysis;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Calls Gemini and converts its structured text response into an
 * {@link EmailAnalysis}.
 */
@Service
public class GeminiService {
    private static final Pattern TONE = Pattern.compile("<tone>(.*?)</tone>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern SUMMARY = Pattern.compile("<summary>(.*?)</summary>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern REPLY = Pattern.compile("<reply>(.*?)</reply>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper mapper;
    private final String apiKey;
    private final String model;
    private final String baseUrl;

    public GeminiService(ObjectMapper mapper,
                         @Value("${gemini.api-key}") String apiKey,
                         @Value("${gemini.model}") String model,
                         @Value("${gemini.base-url}") String baseUrl) {
        this.mapper = mapper;
        this.apiKey = apiKey;
        this.model = model;
        this.baseUrl = baseUrl;
    }

    public EmailAnalysis analyze(String subject, String body) {
        if (apiKey.isBlank()) {
            throw new IllegalStateException("GEMINI_API_KEY is not configured.");
        }
        String prompt = """
                Analyze this email and return exactly these XML-like tags:
                <tone>Positive, Negative, or Neutral (exactly one)</tone>
                <summary>brief summary</summary>
                <reply>polite suggested reply</reply>

                Subject: %s
                Body: %s
                """.formatted(subject, body);
        try {
            String requestJson = mapper.createObjectNode()
                    .set("contents", mapper.createArrayNode()
                            .add(mapper.createObjectNode().set("parts", mapper.createArrayNode()
                                    .add(mapper.createObjectNode().put("text", prompt)))))
                    .toString();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("%s/%s:generateContent?key=%s".formatted(baseUrl, model, apiKey)))
                    .timeout(Duration.ofSeconds(45))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Gemini API returned HTTP " + response.statusCode());
            }
            JsonNode root = mapper.readTree(response.body());
            String text = root.path("candidates").path(0).path("content").path("parts").path(0).path("text").asText("");
            EmailAnalysis analysis = parse(text);
            if (!analysis.isComplete()) {
                throw new IllegalStateException("Gemini returned an incomplete analysis.");
            }
            return analysis;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Gemini analysis was interrupted.", exception);
        } catch (Exception exception) {
            throw new IllegalStateException("Gemini analysis failed: " + exception.getMessage(), exception);
        }
    }

    private EmailAnalysis parse(String text) {
        String tone = match(TONE, text);
        String summary = match(SUMMARY, text);
        String reply = match(REPLY, text);
        if (tone.isBlank() || summary.isBlank() || reply.isBlank()) {
            return new EmailAnalysis(normalizeTone(tone), summary, reply);
        }
        return new EmailAnalysis(normalizeTone(tone), summary, reply);
    }

    private static String match(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private static String normalizeTone(String value) {
        String lower = value.toLowerCase();
        if (lower.contains("positive")) return "Positive";
        if (lower.contains("negative")) return "Negative";
        return value.isBlank() ? "" : "Neutral";
    }
}
