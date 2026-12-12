package com.example.ai_mail.controller;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.repository.EmailRepository;
import com.example.ai_mail.service.NvidiaService;
import com.example.ai_mail.service.EmailIngestionService;
import com.example.ai_mail.service.ZohoService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.boot.test.mock.mockito.MockBean;

import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MailController.class)
@Import({com.example.ai_mail.config.SecurityConfiguration.class,
        com.example.ai_mail.service.EmailService.class})
@ActiveProfiles("test")
class MailControllerTest {
    @Autowired
    private MockMvc mvc;

    @MockBean
    private EmailRepository repository;

    @MockBean
    private NvidiaService nvidia;

    @MockBean
    private ZohoService zoho;

    @MockBean
    private EmailIngestionService ingestion;

    @Test
    void redirectsUnauthenticatedMailboxRequestToLogin() throws Exception {
        mvc.perform(get("/mailbox"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost/login"));
    }

    @Test
    void errorDispatchDoesNotStartAnotherLoginDuringSignIn() throws Exception {
        mvc.perform(get("/error").with(request -> {
            request.setDispatcherType(jakarta.servlet.DispatcherType.ERROR);
            request.setAttribute(jakarta.servlet.RequestDispatcher.ERROR_STATUS_CODE, 404);
            return request;
        })).andExpect(status().isNotFound());
    }

    @Test
    void rejectsPostWithoutCsrfToken() throws Exception {
        mvc.perform(post("/sync").with(user("test-user")))
                .andExpect(status().isForbidden());
    }

    @Test
    void unknownEmailReturnsNotFound() throws Exception {
        when(repository.findById(99L)).thenReturn(Optional.empty());

        mvc.perform(get("/mail/99").with(user("test-user")))
                .andExpect(status().isNotFound());
    }

    @Test
    void viewingEmailDoesNotInvokeNvidiaService() throws Exception {
        Email email = new Email("zoho-1", "sender@example.test", "Subject", "Body", null);
        ReflectionTestUtils.setField(email, "id", 1L);
        when(repository.findAllForList(PageRequest.of(0, 50)))
                .thenReturn(new PageImpl<>(List.of()));
        when(repository.findById(1L)).thenReturn(Optional.of(email));

        mvc.perform(get("/mail/1").with(user("test-user")))
                .andExpect(status().isOk());

        verifyNoInteractions(nvidia);
    }
}
