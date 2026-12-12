package com.example.ai_mail.service;

import com.example.ai_mail.model.EmailAnalysis;
import com.example.ai_mail.model.IncomingEmail;
import com.example.ai_mail.model.TriageResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NvidiaServiceTest {
    private final NvidiaService service = new NvidiaService(
            mock(HttpClient.class), new ObjectMapper(), "key", "model", "https://example.test", 1024, 6000);

    @Test
    void parsesWellFormedAnalysisTags() {
        EmailAnalysis result = service.parse("<tone>Positive</tone><summary>Short summary</summary>"
                + "<reply>Thanks for the note.</reply>");

        assertThat(result).isEqualTo(new EmailAnalysis("Positive", "Short summary", "Thanks for the note."));
    }

    @Test
    void acceptsReplyWhenClosingTagIsMissing() {
        EmailAnalysis result = service.parse("<tone>Neutral</tone><summary>Summary</summary><reply>Reply continues");

        assertThat(result.reply()).isEqualTo("Reply continues");
        assertThat(result.isComplete()).isTrue();
    }

    @Test
    void removesThinkingBlocksBeforeParsing() {
        EmailAnalysis result = service.parse("<think>private reasoning</think><tone>Negative</tone>"
                + "<summary>Summary</summary><reply>Reply</reply>");

        assertThat(result.tone()).isEqualTo("Negative");
        assertThat(result.summary()).isEqualTo("Summary");
    }

    @Test
    void defaultsGarbageAndAmbiguousToneValuesToNeutral() {
        assertThat(service.parse("garbage")).isEqualTo(new EmailAnalysis("Neutral", "", ""));
        assertThat(service.parse("<tone>positive mood</tone><summary>S</summary><reply>R</reply>").tone())
                .isEqualTo("Neutral");
        assertThat(service.parse("<tone>  </tone><summary>S</summary><reply>R</reply>").tone())
                .isEqualTo("Neutral");
    }

    private final HttpClient http = mock(HttpClient.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final NvidiaService structured = new NvidiaService(
            http, mapper, "key", "model", "https://example.test/v1/", 1024, 1000);
    private final IncomingEmail incoming = new IncomingEmail("id", "thread", "Sam", "sam@example.test",
            List.of("lee@example.test"), "Renewal", "Lee, review the draft before July 1.", null);

    @Test
    void retriesIncompleteJsonAndSanitizesTheStructuredResult() throws Exception {
        String valid = """
                <think>ignored {notes}</think>
                ```json
                {"category":"work","confidence":0.91,"sentiment":-1,"topics":["Renewal"],
                 "actionItems":[{"description":"Review the draft","assignee":"Lee@Example.test",
                                 "dueDate":"2026-07-01","status":"pending"}],
                 "meetingRequest":null}
                ```
                """;
        doReturn(response(200, "{}"), response(200, valid)).when(http).send(any(HttpRequest.class), any());

        TriageResult result = structured.extract(incoming);
        assertThat(result.triageStage()).isEqualTo("LLM");
        assertThat(result.category()).isEqualTo("WORK");
        assertThat(result.sentiment()).isEqualTo(-1);
        assertThat(result.confidence()).isEqualTo(0.91);
        assertThat(result.topics()).containsExactly("Renewal");
        assertThat(result.actionItems()).containsExactly(
                new TriageResult.ActionItem("Review the draft", "lee@example.test", "2026-07-01", "PENDING"));
        assertThat(result.llmCallsSkipped()).isZero();
        verify(http, times(2)).send(any(HttpRequest.class), any());
    }

    @Test
    void defaultsFieldsOmittedFromAnOtherwiseValidResponse() throws Exception {
        doReturn(response(200, "{\"confidence\":0.72}")).when(http).send(any(HttpRequest.class), any());

        TriageResult result = structured.extract(incoming);

        assertThat(result.category()).isEqualTo("GENERAL");
        assertThat(result.confidence()).isEqualTo(0.72);
        assertThat(result.sentiment()).isZero();
        assertThat(result.topics()).isEmpty();
        assertThat(result.actionItems()).isEmpty();
        verify(http).send(any(HttpRequest.class), any());
    }

    @Test
    void unwrapsAndNormalizesFencedAliasResponse() throws Exception {
        String nested = """
                <think>ignored</think>
                ```json
                {"triage_result":{"CLASSIFICATION":"business","CONFIDENCE_SCORE":0.83,
                  "sentiment_score":-1,"TOPIC":["Renewal"],
                  "action_items":[{"description":"Review the draft","assignee":"Lee",
                    "dueDate":"2026-07-01","status":"pending"}],"meeting_request":null}}
                ```
                """;
        doReturn(response(200, nested)).when(http).send(any(HttpRequest.class), any());

        TriageResult result = structured.extract(incoming);

        assertThat(result.category()).isEqualTo("WORK");
        assertThat(result.confidence()).isEqualTo(0.83);
        assertThat(result.sentiment()).isEqualTo(-1);
        assertThat(result.topics()).containsExactly("Renewal");
        assertThat(result.actionItems()).containsExactly(
                new TriageResult.ActionItem("Review the draft", "Lee", "2026-07-01", "PENDING"));
        verify(http).send(any(HttpRequest.class), any());
    }

    @Test
    void rejectsInvalidConfidenceAfterBoundedRetry() throws Exception {
        String invalid = """
                {"category":"WORK","confidence":5,"sentiment":0,"topics":[],"actionItems":[],"meetingRequest":null}
                """;
        doReturn(response(200, invalid)).when(http).send(any(HttpRequest.class), any());

        assertThatThrownBy(() -> structured.extract(incoming)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("two attempts");
        verify(http, times(2)).send(any(HttpRequest.class), any());
    }

    @Test
    void leavesPermanentApiErrorsForTheCallerWithoutRetry() throws Exception {
        doReturn(response(401, "")).when(http).send(any(HttpRequest.class), any());

        assertThatThrownBy(() -> structured.extract(incoming)).hasMessageContaining("401");
        verify(http).send(any(HttpRequest.class), any());
    }

    @SuppressWarnings("unchecked")
    private HttpResponse<String> response(int status, String content) {
        var envelope = mapper.createObjectNode();
        envelope.putArray("choices").addObject().putObject("message").put("content", content);
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(envelope.toString());
        return response;
    }
}
