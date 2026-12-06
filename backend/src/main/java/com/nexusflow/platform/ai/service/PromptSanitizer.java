package com.nexusflow.platform.ai.service;

import org.springframework.stereotype.Component;

@Component
public class PromptSanitizer {

    private static final int MAX_QUESTION_LENGTH = 2000;

    public String sanitizeQuestion(String rawQuestion) {
        if (rawQuestion == null || rawQuestion.isBlank()) {
            throw new IllegalArgumentException("Triage question must not be empty");
        }
        String cleaned = rawQuestion
                .replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", " ")
                .trim();
        if (cleaned.length() > MAX_QUESTION_LENGTH) {
            cleaned = cleaned.substring(0, MAX_QUESTION_LENGTH);
        }
        return cleaned;
    }
}
