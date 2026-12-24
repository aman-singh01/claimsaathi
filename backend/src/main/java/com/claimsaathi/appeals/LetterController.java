package com.claimsaathi.appeals;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.UUID;

@RestController
@RequestMapping("/api/cases/{id}/letter")
class LetterController {
    record EditedLetter(String content, String basis) {
    }

    private final LetterService letters;

    LetterController(LetterService letters) {
        this.letters = letters;
    }

    @GetMapping
    LetterService.Letter get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return letters.get(user(jwt), id);
    }

    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void save(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody EditedLetter letter) {
        letters.save(user(jwt), id, letter.content(), letter.basis());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void discard(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        letters.discard(user(jwt), id);
    }

    @GetMapping("/pdf")
    ResponseEntity<byte[]> pdf(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) throws IOException {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .body(LetterPdf.render(letters.get(user(jwt), id).content()));
    }

    private static UUID user(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }
}
