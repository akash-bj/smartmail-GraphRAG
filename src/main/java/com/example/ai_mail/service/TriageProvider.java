package com.example.ai_mail.service;

import com.example.ai_mail.model.IncomingEmail;
import com.example.ai_mail.model.TriageResult;

@FunctionalInterface
public interface TriageProvider {
    TriageResult extract(IncomingEmail email);
}
