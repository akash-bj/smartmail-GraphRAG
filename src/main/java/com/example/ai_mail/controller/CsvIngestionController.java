package com.example.ai_mail.controller;

import com.example.ai_mail.service.BenchmarkTrace;
import com.example.ai_mail.service.CsvIngestionService;
import com.example.ai_mail.service.SyncResult;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.io.InputStream;

@Controller
public class CsvIngestionController {
    private final CsvIngestionService csv;

    public CsvIngestionController(CsvIngestionService csv) {
        this.csv = csv;
    }

    @PostMapping(value = "/api/ingest/csv", params = "benchmark=true", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseBody
    public java.util.Map<String, Object> benchmarkUpload(@RequestParam("file") MultipartFile file) {
        return BenchmarkTrace.capture(() -> upload(file));
    }

    @PostMapping(value = "/api/ingest/csv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseBody
    public SyncResult upload(@RequestParam("file") MultipartFile file) {
        try (InputStream stream = file.getInputStream()) {
            return csv.ingest(stream);
        } catch (IOException | IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Upload a UTF-8 CSV with a subject or body column and valid CSV quoting.", exception);
        }
    }

    @PostMapping(value = "/mailbox/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public String importUpload(@RequestParam("file") MultipartFile file, RedirectAttributes flash) {
        try {
            report(upload(file), flash);
        } catch (ResponseStatusException exception) {
            flash.addFlashAttribute("message", exception.getReason());
        }
        return "redirect:/mailbox";
    }

    @PostMapping("/mailbox/import/sample")
    public String importSample(RedirectAttributes flash) throws IOException {
        try (InputStream stream = new ClassPathResource("datasets/corporate_emails_200.csv").getInputStream()) {
            report(csv.ingest(stream), flash);
        }
        return "redirect:/mailbox";
    }

    private static void report(SyncResult result, RedirectAttributes flash) {
        flash.addFlashAttribute("message", "CSV import complete. %d imported, %d updated, %d failed."
                .formatted(result.imported(), result.updated(), result.failed()));
    }
}
