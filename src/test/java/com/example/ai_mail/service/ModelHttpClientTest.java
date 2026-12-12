package com.example.ai_mail.service;

import com.example.ai_mail.model.IncomingEmail;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ModelHttpClientTest {
    private final HttpClient http = mock(HttpClient.class);

    @Test
    void embeddingRecoversFromRateLimitAndTemporaryProviderFailure() throws Exception {
        doReturn(response(429, ""), response(503, ""), response(200, "{\"data\":[{\"embedding\":[1,0]}]}"))
                .when(http).send(any(HttpRequest.class), any());
        var embeddings = new OpenAiCompatibleEmbeddingService(http, new ObjectMapper(), "http://localhost", "test",
                "test-model", 2, "nvidia");
        assertThat(embeddings.embed("hello")).containsExactly(1.0, 0.0);
        verify(http, times(3)).send(any(HttpRequest.class), any());
    }

    @Test
    void chatExhaustsTransportRetriesOnceWithoutRetryingAsMalformedExtraction() throws Exception {
        doReturn(response(503, "")).when(http).send(any(HttpRequest.class), any());
        var chat = new NvidiaService(http, new ObjectMapper(), "test", "model", "http://localhost", 128, 128);
        var email = new IncomingEmail("id", "thread", "A", "a@test.org", List.of(), "Hello", "Notes", null);
        assertThatThrownBy(() -> chat.extract(email)).hasMessageContaining("503");
        verify(http, times(3)).send(any(HttpRequest.class), any());
    }

    @Test
    void interruptWhileWaitingForIngestionSlotDoesNotSendAnotherRequest() throws Exception {
        doReturn(response(200, "")).when(http).send(any(HttpRequest.class), any());
        var client = new ModelHttpClient(http, 60000);
        var request = HttpRequest.newBuilder(URI.create("http://localhost")).GET().build();
        client.send(request, true);
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> client.send(request, true)).isInstanceOf(InterruptedException.class);
        } finally {
            Thread.interrupted();
        }
        verify(http).send(any(HttpRequest.class), any());
    }

    @SuppressWarnings("unchecked")
    private HttpResponse<String> response(int status, String body) {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        return response;
    }
}
