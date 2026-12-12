package com.example.ai_mail.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

@Service
public class ZohoService {
    private final HttpClient http;
    private final ObjectMapper mapper;
    private final String accountsUrl;
    private final String apiDomain;
    private final String clientId;
    private final String clientSecret;
    private final String refreshToken;
    private final String accountId;
    private final int syncLimit;
    private volatile String accessToken;
    private volatile Instant tokenExpiresAt = Instant.EPOCH;

    public ZohoService(HttpClient http, ObjectMapper mapper,
                       @Value("${zoho.accounts-url}") String accountsUrl,
                       @Value("${zoho.api-domain}") String apiDomain,
                       @Value("${zoho.client-id}") String clientId,
                       @Value("${zoho.client-secret}") String clientSecret,
                       @Value("${zoho.refresh-token}") String refreshToken,
                       @Value("${zoho.account-id}") String accountId,
                       @Value("${zoho.sync-limit:10}") int syncLimit) {
        this.http = http;
        this.mapper = mapper;
        this.accountsUrl = accountsUrl;
        this.apiDomain = apiDomain;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.refreshToken = refreshToken;
        this.accountId = accountId;
        this.syncLimit = syncLimit;
    }

    boolean hasSyncCredentials() {
        return !clientId.isBlank() && !clientSecret.isBlank() && !refreshToken.isBlank() && !accountId.isBlank();
    }

    public JsonNode getEmails() {
        return get("%s/api/accounts/%s/messages/view?limit=%d&sortorder=false"
                .formatted(apiDomain, accountId, syncLimit));
    }

    public String getEmailContent(String folderId, String messageId) {
        JsonNode result = get("%s/api/accounts/%s/folders/%s/messages/%s/content"
                .formatted(apiDomain, accountId, folderId, messageId));
        return clean(result.path("data").path("content").asText(""));
    }

    private JsonNode get(String url) {
        try {
            String usedToken = token();
            HttpResponse<String> response = sendGet(url, usedToken);
            if (response.statusCode() == 401) {
                clearToken(usedToken);
                response = sendGet(url, token());
            }
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("Zoho API returned HTTP " + response.statusCode());
            }
            return mapper.readTree(response.body());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Zoho request was interrupted.", exception);
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Zoho request failed: " + exception.getMessage(), exception);
        }
    }

    private HttpResponse<String> sendGet(String url, String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url))
                .header("Authorization", "Zoho-oauthtoken " + token)
                .GET().build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String token() {
        String current = accessToken;
        if (current != null && !current.isBlank() && Instant.now().isBefore(tokenExpiresAt)) {
            return current;
        }
        synchronized (this) {
            current = accessToken;
            if (current != null && !current.isBlank() && Instant.now().isBefore(tokenExpiresAt)) {
                return current;
            }
            try {
                String form = "refresh_token=" + encode(refreshToken) + "&client_id=" + encode(clientId)
                        + "&client_secret=" + encode(clientSecret) + "&grant_type=refresh_token";
                HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(accountsUrl + "/oauth/v2/token"))
                        .timeout(Duration.ofSeconds(30))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(form)).build();
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                JsonNode result;
                try {
                    result = mapper.readTree(response.body());
                } catch (Exception parseException) {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        throw new IllegalStateException("HTTP " + response.statusCode(), parseException);
                    }
                    throw parseException;
                }
                String zohoError = result == null ? "" : result.path("error").asText("");
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IllegalStateException("HTTP " + response.statusCode()
                            + (zohoError.isBlank() ? "" : ": " + zohoError));
                }
                if (!zohoError.isBlank()) {
                    throw new IllegalStateException(zohoError);
                }
                String newToken = result == null ? "" : result.path("access_token").asText("");
                if (newToken.isBlank()) {
                    throw new IllegalStateException("Zoho token was not returned.");
                }
                long expiresIn = result == null ? 3600 : result.path("expires_in").asLong(3600);
                accessToken = newToken;
                tokenExpiresAt = Instant.now().plusSeconds(Math.max(0, expiresIn - 60));
                return newToken;
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Zoho token request was interrupted.", exception);
            } catch (IllegalStateException exception) {
                throw new IllegalStateException("Zoho authentication failed: " + exception.getMessage(), exception);
            } catch (Exception exception) {
                throw new IllegalStateException("Zoho authentication failed: " + exception.getMessage(), exception);
            }
        }
    }

    private synchronized void clearToken(String usedToken) {
        if (Objects.equals(accessToken, usedToken)) {
            accessToken = null;
            tokenExpiresAt = Instant.EPOCH;
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    static String clean(String html) {
        Document document = Jsoup.parse(html == null ? "" : html);
        document.select("style, script, head").remove();
        for (Element paragraph : document.select("p")) {
            paragraph.before(new TextNode("\n"));
            paragraph.after(new TextNode("\n"));
        }
        document.select("br").forEach(element -> element.replaceWith(new TextNode("\n")));
        String text = document.body().wholeText().replace("\r\n", "\n").replace('\r', '\n')
                .replace('\u00a0', ' ');
        return text.replaceAll("\\n{3,}", "\n\n").trim();
    }
}
