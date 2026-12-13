package com.example.ai_mail.service;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.model.GraphContextBundle;
import com.example.ai_mail.model.GraphContextBundle.Citations;
import com.example.ai_mail.model.ReplyEmail;
import com.example.ai_mail.model.TriageResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ReplyGenerationServiceTest {
    private final NvidiaService chat = mock(NvidiaService.class);
    private final ObjectMapper mapper = new ObjectMapper();
    private final ReplyGenerationService replies = new ReplyGenerationService(chat, mapper);
    private final GraphContextBundle context = new GraphContextBundle("Review due 2026-07-01 [old#0] from [old].",
            new Citations(List.of("zoho:1", "old"), List.of("Renewal"), List.of("old#0")));
    private final JsonNode draft = mapper.createObjectNode().put("disposition", "DRAFT").put("draftV1", "Initial draft");

    @ParameterizedTest
    @CsvSource({"-1,empathetic and formal", "0,crisp and professional", "1,warm and collaborative"})
    void refinesDraftUsingIncomingToneAndGroundedCitations(int polarity, String tone) throws Exception {
        var email = new ReplyEmail("zoho:1", "sam@example.test", "Review?", "What is due?", null,
                "WORK", polarity, true);
        when(chat.completeJson(anyString(), any())).thenAnswer(call -> {
            var input = call.getArgument(1, JsonNode.class);
            assertThat(input.path("context").path("contextText").asText()).contains("2026-07-01");
            if (!input.has("draftV1")) return draft;
            assertThat(input.path("tone").textValue()).isEqualTo(tone);
            assertThat(input.path("draftV1").textValue()).isEqualTo("Initial draft");
            return refined("Review is due 2026-07-01 [old#0] [old].", "old#0");
        });

        var reply = replies.generate(email, context);
        assertThat(reply.draftV1()).isEqualTo("Initial draft");
        assertThat(reply.critiqueNotes()).isEqualTo("Checked the due date against the open task.");
        assertThat(reply.finalReply()).contains("2026-07-01");
        assertThat(reply.citations().taskIds()).containsExactly("old#0");
        assertThat(reply.muted()).isFalse();
        verify(chat, times(2)).completeJson(anyString(), any());
    }

    @Test
    void mutesKnownSpamAndFyiBeforeCallingModel() {
        Email spam = source("Update", "Sale");
        spam.setTriage(new TriageResult("REGEX", "SPAM", 1, 0, List.of(), List.of(), null, 0, 1));
        for (Email email : List.of(spam, source("FYI: release notes", "No action required."))) {
            var reply = replies.generate(ReplyEmail.from(email), context);
            assertThat(reply.muted()).isTrue();
            assertThat(reply.muteReason()).isNotBlank();
            assertThat(reply.draftV1()).isEmpty();
            assertThat(reply.finalReply()).isEmpty();
        }
        verifyNoInteractions(chat);
    }

    @Test
    void fyiPrefixDoesNotMuteARequestOrStructuredTask() {
        assertThat(ReplyEmail.from(source("FYI: release", "Could you review it?")).muteReason()).isNull();
        Email actionable = source("FYI: release", "The review is yours.");
        actionable.setTriage(new TriageResult("LLM", "WORK", .9, 1, List.of(),
                List.of(new TriageResult.ActionItem("Review", null, null, "PENDING")), null, 0, 0));
        assertThat(ReplyEmail.from(actionable).muteReason()).isNull();
    }

    @Test
    void mutesAnImplicitInformationalUpdateDuringDraftStep() {
        when(chat.completeJson(anyString(), any())).thenReturn(mapper.createObjectNode().put("disposition", "FYI_ONLY"));
        var reply = replies.generate(ReplyEmail.from(source("Newsletter", "Last week's headlines.")), context);
        assertThat(reply.muted()).isTrue();
        assertThat(reply.finalReply()).isEmpty();
        verify(chat).completeJson(anyString(), any());
    }

    @Test
    void addsIncomingIdOnceWithoutRetryWhenModelCitesOnlyHistory() throws Exception {
        var result = refined("Review is pending [old].", "old#0");
        ((com.fasterxml.jackson.databind.node.ArrayNode) result.at("/citations/emailIds")).remove(0);
        when(chat.completeJson(anyString(), any())).thenReturn(draft, result);
        var reply = replies.generate(ReplyEmail.from(source("Review", "Please review")), context);
        assertThat(reply.citations().emailIds()).containsExactly("zoho:1", "old");
        verify(chat, times(2)).completeJson(anyString(), any());
    }

    @Test
    void retriesUnknownEvidenceAndRechecksInlineIds() throws Exception {
        when(chat.completeJson(anyString(), any())).thenReturn(draft, refined("Check [fake]", "fake"),
                refined("Check [old#0]", "old#0"), draft, refined("Check [fake]", "old#0"));
        var email = ReplyEmail.from(source("Review", "Please review"));
        assertThat(replies.generate(email, context).citations().emailIds()).containsExactly("zoho:1", "old");
        assertThatThrownBy(() -> replies.generate(email, context)).hasMessageContaining("Inline citation");
        verify(chat, times(6)).completeJson(anyString(), any());
    }

    @Test
    void retriesOnlyRefinementWhenDateIsUnsupported() throws Exception {
        when(chat.completeJson(anyString(), any())).thenReturn(draft, refined("Due 2027-12-31", "old#0"),
                refined("Review is pending [old#0].", "old#0"));
        var reply = replies.generate(ReplyEmail.from(source("Review", "Please review")), context);
        assertThat(reply.finalReply()).isEqualTo("Review is pending [old#0].");
        assertThat(reply.draftV1()).isEqualTo("Initial draft");
        verify(chat).completeJson(contains("unsupported date"), any());
        verify(chat, times(3)).completeJson(anyString(), any());
    }

    @Test
    void rejectsFabricatedDatesAndCitationIdsInRefinement() throws Exception {
        when(chat.completeJson(anyString(), any())).thenReturn(draft, refined("Due 2027-12-31", "old#0"),
                refined("Due 2028-01-01", "old#0"), draft, refined("Review [made-up]", "made-up"));
        var source = ReplyEmail.from(source("Review", "Please review"));
        assertThatThrownBy(() -> replies.generate(source, context)).hasMessageContaining("unsupported date");
        assertThatThrownBy(() -> replies.generate(source, context)).hasMessageContaining("unknown evidence");
    }

    private JsonNode refined(String text, String task) throws Exception {
        var result = mapper.readTree("""
                {"critiqueNotes":"Checked the due date against the open task.","citations":{
                 "emailIds":["zoho:1","old"],"topics":[],"taskIds":[]}}
                """);
        ((com.fasterxml.jackson.databind.node.ArrayNode) result.at("/citations/taskIds")).add(task);
        return ((com.fasterxml.jackson.databind.node.ObjectNode) result).put("finalReply", text);
    }

    private Email source(String subject, String body) {
        return new Email("1", "sam@example.test", subject, body, null);
    }
}
