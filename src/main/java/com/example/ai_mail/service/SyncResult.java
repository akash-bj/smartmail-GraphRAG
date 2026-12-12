package com.example.ai_mail.service;

public record SyncResult(int imported, int updated, int failed) {
    static class Counter {
        private int imported, updated, failed;

        void add(EmailIngestionService.Outcome outcome) {
            switch (outcome) {
                case IMPORTED -> imported++;
                case UPDATED -> updated++;
                case FAILED -> failed++;
            }
        }

        SyncResult result() {
            return new SyncResult(imported, updated, failed);
        }
    }
}
