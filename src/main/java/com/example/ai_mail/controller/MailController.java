package com.example.ai_mail.controller;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.service.EmailService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Web controller for the landing page, mailbox, analysis, and synchronization
 * actions.
 */
@Controller
public class MailController {
    private final EmailService emailService;

    public MailController(EmailService emailService) {
        this.emailService = emailService;
    }

    /** Renders the application landing page. */
    @GetMapping("/")
    public String home() {
        return "home";
    }

    /**
     * Renders the mailbox and, when an ID is supplied, the selected email.
     * Missing analysis is generated lazily on the first open.
     */
    @GetMapping({"/mailbox", "/mail/{id}"})
    public String mailbox(@PathVariable(required = false) Long id,
                          @org.springframework.web.bind.annotation.RequestParam(required = false) String error,
                          Model model) {
        model.addAttribute("emails", emailService.findAll());
        if (id != null) {
            Email email = emailService.findById(id);
            if (!hasAnalysis(email)) {
                try {
                    emailService.analyzeAndStore(id);
                    email = emailService.findById(id);
                } catch (RuntimeException exception) {
                    model.addAttribute("analysisError", "AI analysis is unavailable right now. Please try again later.");
                }
            }
            model.addAttribute("selected", email);
        }
        if (error != null) model.addAttribute("analysisError", error);
        return "mailbox";
    }

    /** Forces a new Gemini analysis for an existing email. */
    @GetMapping("/reanalyze/{id}")
    public String reanalyze(@PathVariable long id, RedirectAttributes redirectAttributes) {
        try {
            emailService.analyzeAndStore(id);
        } catch (RuntimeException exception) {
            redirectAttributes.addAttribute("error", "AI analysis is unavailable right now. Please try again later.");
        }
        return "redirect:/mail/" + id;
    }

    /** Imports the latest Zoho messages and redirects back to the mailbox. */
    @GetMapping("/sync")
    public String sync(RedirectAttributes redirectAttributes) {
        try {
            emailService.sync();
            redirectAttributes.addFlashAttribute("message", "Sync Complete!");
        } catch (RuntimeException exception) {
            redirectAttributes.addFlashAttribute("message", "Sync failed. Check Zoho configuration and try again.");
        }
        return "redirect:/mailbox";
    }

    private static boolean hasAnalysis(Email email) {
        return hasText(email.tone()) && hasText(email.summary()) && hasText(email.reply());
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
