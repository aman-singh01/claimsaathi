package com.claimsaathi.questions;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Questions are sent in the body: they can be about someone's health, and addresses end up in logs. */
@RestController
@RequestMapping("/api/cases/{id}/policy")
class QuestionController {
    record Question(String question) {
    }

    private final QuestionService questions;

    QuestionController(QuestionService questions) {
        this.questions = questions;
    }

    @PostMapping("/search")
    QuestionService.Found search(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody Question body) {
        return questions.search(UUID.fromString(jwt.getSubject()), id, body.question());
    }

    @PostMapping("/answer")
    QuestionService.Explanation answer(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody Question body) {
        return questions.explain(UUID.fromString(jwt.getSubject()), id, body.question());
    }
}
