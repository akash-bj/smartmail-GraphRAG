package com.example.ai_mail.controller;

import com.example.ai_mail.model.Email;
import com.example.ai_mail.service.EmailService;
import com.example.ai_mail.service.SyncResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class MailController {
    private static final Logger log = LoggerFactory.getLogger(MailController.class);
    private static final int PAGE_SIZE = 50;

    private final EmailService emailService;

    public MailController(EmailService emailService) {
        this.emailService = emailService;
    }

    @GetMapping("/")
    public String home() {
        return "home";
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/mailbox")
    public String mailbox(@RequestParam(defaultValue = "0") int page, Model model) {
        return renderMailbox(page, null, model);
    }

    @GetMapping("/mail/{id}")
    public String viewEmail(@PathVariable long id,
                            @RequestParam(defaultValue = "0") int page,
                            Model model) {
        return renderMailbox(page, emailService.findById(id), model);
    }

    @PostMapping("/mail/{id}/analyze")
    public String analyze(@PathVariable long id, RedirectAttributes redirectAttributes) {
        try {
            emailService.analyzeAndStore(id);
        } catch (RuntimeException exception) {
            log.error("AI analysis failed for email {}", id, exception);
            redirectAttributes.addFlashAttribute("analysisError",
                    "AI analysis is unavailable right now. Please try again later.");
        }
        return "redirect:/mail/" + id;
    }

    @PostMapping("/sync")
    public String sync(RedirectAttributes redirectAttributes) {
        try {
            SyncResult result = emailService.sync();
            redirectAttributes.addFlashAttribute("message",
                    "Sync complete: %d imported, %d updated, %d failed."
                            .formatted(result.imported(), result.updated(), result.failed()));
        } catch (RuntimeException exception) {
            log.error("Zoho email sync failed", exception);
            redirectAttributes.addFlashAttribute("message",
                    "Sync failed. Check Zoho configuration and try again.");
        }
        return "redirect:/mailbox";
    }

    private String renderMailbox(int requestedPage, Email selected, Model model) {
        int pageNumber = Math.max(0, requestedPage);
        Page<?> emails = emailService.findAll(PageRequest.of(pageNumber, PAGE_SIZE));
        model.addAttribute("emails", emails.getContent());
        model.addAttribute("currentPage", emails.getNumber());
        model.addAttribute("totalPages", emails.getTotalPages());
        model.addAttribute("hasPrevious", emails.hasPrevious());
        model.addAttribute("hasNext", emails.hasNext());
        model.addAttribute("previousPage", Math.max(0, emails.getNumber() - 1));
        model.addAttribute("nextPage", emails.getNumber() + 1);
        model.addAttribute("selected", selected);
        return "mailbox";
    }
}
