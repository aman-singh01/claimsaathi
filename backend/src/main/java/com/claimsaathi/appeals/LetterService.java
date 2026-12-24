package com.claimsaathi.appeals;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditReport;
import com.claimsaathi.cases.CaseService;
import com.claimsaathi.shared.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** A letter is drafted afresh on every read until the user saves their own version. */
@Service
class LetterService {
    private static final int MAX_LENGTH = 50_000;
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    /**
     * basis identifies the results a letter was written from and is sent back when saving. outdated means
     * the results have changed since. blanks are the parts in square brackets that only the user can fill in.
     */
    record Letter(String content, String basis, boolean saved, boolean outdated, List<String> blanks) {
    }

    private record Saved(String content, String basis) {
    }

    private final JdbcClient jdbc;
    private final CaseService cases;

    LetterService(JdbcClient jdbc, CaseService cases) {
        this.jdbc = jdbc;
        this.cases = cases;
    }

    Letter get(UUID userId, UUID caseId) {
        AuditContext claim = cases.claim(userId, caseId);
        AuditReport report = cases.report(userId, caseId);
        String draft = LetterWriter.write(claim, report)
                .orElseThrow(() -> ApiException.conflict("There is nothing to ask the insurer about this claim"));
        String basis = hash(draft);
        Optional<Saved> saved = jdbc.sql("SELECT content, basis FROM letters WHERE case_id = ?").param(caseId)
                .query(Saved.class).optional();
        return saved.map(s -> new Letter(s.content(), s.basis(), true, !s.basis().equals(basis), LetterWriter.BLANKS))
                .orElseGet(() -> new Letter(LocalDate.now(INDIA).format(DATE) + "\n\n" + draft, basis, false, false, LetterWriter.BLANKS));
    }

    void save(UUID userId, UUID caseId, String content, String basis) {
        cases.status(userId, caseId);
        if (content == null || content.isBlank()) {
            throw ApiException.badRequest("The letter is empty");
        }
        if (content.length() > MAX_LENGTH) {
            throw ApiException.badRequest("The letter is too long");
        }
        if (basis == null || !basis.matches("[0-9a-f]{64}")) {
            throw ApiException.badRequest("basis must be the one received with the letter");
        }
        String clean = content.replace("\r\n", "\n").replaceAll("[\\p{Cntrl}&&[^\n\t]]", "");
        jdbc.sql("""
                INSERT INTO letters (case_id, content, basis) VALUES (?, ?, ?)
                ON CONFLICT (case_id) DO UPDATE SET content = excluded.content, basis = excluded.basis, updated_at = now()""")
                .params(caseId, clean, basis).update();
    }

    /** Goes back to a fresh draft. */
    void discard(UUID userId, UUID caseId) {
        cases.status(userId, caseId);
        jdbc.sql("DELETE FROM letters WHERE case_id = ?").param(caseId).update();
    }

    private static String hash(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
