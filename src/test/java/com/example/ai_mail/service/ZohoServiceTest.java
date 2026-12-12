package com.example.ai_mail.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayDeque;
import java.util.Queue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

class ZohoServiceTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void cleansEntitiesDangerousTagsNestedTagsAndBlockBreaks() {
        String cleaned = ZohoService.clean("""
                <head><title>hidden</title></head><style>.x { color: red }</style>
                <script>alert('hidden')</script><p>Hello &amp; welcome <b>friend</b></p>
                <p>Line&nbsp;two<br>line three</p>
                """);

        assertThat(cleaned).contains("Hello & welcome friend", "Line two\nline three")
                .doesNotContain("hidden", "alert", "color: red");
    }

    @Test
    void refreshesTokenAndRetriesApiOnceAfterUnauthorizedResponse() throws Exception {
        HttpClient http = mock(HttpClient.class);
        HttpResponse<String> firstToken = response(200, "{\"access_token\":\"first\",\"expires_in\":3600}");
        HttpResponse<String> unauthorized = response(401, "{}");
        HttpResponse<String> secondToken = response(200, "{\"access_token\":\"second\",\"expires_in\":3600}");
        HttpResponse<String> success = response(200, "{\"data\":[]}");
        Queue<HttpResponse<String>> responses = new ArrayDeque<>(
                java.util.List.of(firstToken, unauthorized, secondToken, success));
        Queue<String> authorizations = new ArrayDeque<>();
        doAnswer(invocation -> {
            HttpRequest request = invocation.getArgument(0);
            if (request.uri().getPath().endsWith("/messages/view")) {
                authorizations.add(request.headers().firstValue("Authorization").orElse(""));
            }
            return responses.remove();
        }).when(http).send(any(HttpRequest.class), any());

        ZohoService zoho = service(http);
        assertThat(zoho.getEmails().path("data").isArray()).isTrue();

        assertThat(authorizations).containsExactly("Zoho-oauthtoken first", "Zoho-oauthtoken second");
        verify(http, times(4)).send(any(HttpRequest.class), any());
    }

    @Test
    void includesZohoTokenErrorInAuthenticationException() throws Exception {
        HttpClient http = mock(HttpClient.class);
        doAnswer(invocation -> response(400, "{\"error\":\"invalid_client\"}"))
                .when(http).send(any(HttpRequest.class), any());

        assertThatThrownBy(() -> service(http).getEmails())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("invalid_client");
    }

    private static ZohoService service(HttpClient http) {
        return new ZohoService(http, MAPPER, "https://accounts.example", "https://mail.example",
                "client", "secret", "refresh", "account", 10);
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<String> response(int status, String body) {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        return response;
    }
}
