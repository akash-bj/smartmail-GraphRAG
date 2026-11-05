package com.example.ai_mail.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Pattern;

/**
 * Encapsulates Zoho OAuth, inbox retrieval, message-content retrieval, and
 * HTML-to-text cleanup.
 */
@Service
public class ZohoService {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper mapper;
    private final String accountsUrl, apiDomain, clientId, clientSecret, refreshToken, accountId;
    private String accessToken;

    public ZohoService(ObjectMapper mapper,
                       @Value("${zoho.accounts-url}") String accountsUrl,
                       @Value("${zoho.api-domain}") String apiDomain,
                       @Value("${zoho.client-id}") String clientId,
                       @Value("${zoho.client-secret}") String clientSecret,
                       @Value("${zoho.refresh-token}") String refreshToken,
                       @Value("${zoho.account-id}") String accountId) {
        this.mapper = mapper;
        this.accountsUrl = accountsUrl;
        this.apiDomain = apiDomain;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.refreshToken = refreshToken;
        this.accountId = accountId;
    }

    public JsonNode getEmails() {
        return get("%s/api/accounts/%s/messages/view?limit=10&sortorder=false".formatted(apiDomain, accountId));
    }

    public String getEmailContent(String folderId, String messageId) {
        JsonNode result = get("%s/api/accounts/%s/folders/%s/messages/%s/content".formatted(
                apiDomain, accountId, folderId, messageId));
        return clean(result.path("data").path("content").asText(""));
    }

    private JsonNode get(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url))
                    .header("Authorization", "Zoho-oauthtoken " + token())
                    .GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Zoho API returned HTTP " + response.statusCode());
            }
            return mapper.readTree(response.body());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Zoho request was interrupted.", exception);
        } catch (Exception exception) {
            throw new IllegalStateException("Zoho request failed: " + exception.getMessage(), exception);
        }
    }

    private String token() {
        if (accessToken != null && !accessToken.isBlank()) return accessToken;
        try {
            String form = "refresh_token=" + encode(refreshToken) + "&client_id=" + encode(clientId)
                    + "&client_secret=" + encode(clientSecret) + "&grant_type=refresh_token";
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(accountsUrl + "/oauth/v2/token"))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form)).build();
            JsonNode result = mapper.readTree(http.send(request, HttpResponse.BodyHandlers.ofString()).body());
            accessToken = result.path("access_token").asText("");
            if (accessToken.isBlank()) throw new IllegalStateException("Zoho token was not returned.");
            return accessToken;
        } catch (Exception exception) {
            throw new IllegalStateException("Zoho authentication failed: " + exception.getMessage(), exception);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String clean(String html) {
        String text = Pattern.compile("<br\\s*/?>", Pattern.CASE_INSENSITIVE).matcher(html).replaceAll("\n");
        text = Pattern.compile("</p>", Pattern.CASE_INSENSITIVE).matcher(text).replaceAll("\n\n");
        return Pattern.compile("<[^>]+>").matcher(text).replaceAll("").replace("&nbsp;", " ").trim();
    }
}
