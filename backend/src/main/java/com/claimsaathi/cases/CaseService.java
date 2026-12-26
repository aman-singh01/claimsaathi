package com.claimsaathi.cases;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditReport;
import com.claimsaathi.extraction.Extraction;
import com.claimsaathi.extraction.ReviewNote;
import com.claimsaathi.jobs.JobQueue;
import com.claimsaathi.jobs.JobType;
import com.claimsaathi.shared.ApiException;
import com.claimsaathi.shared.AppProperties;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Every method takes the signed-in user, and treats another user's case as if it did not exist. */
@Service
public class CaseService {
    private static final int MAX_CASES = 20;

    public record CaseSummary(UUID id, String title, CaseStatus status, String failureReason,
                              OffsetDateTime createdAt, OffsetDateTime expiresAt) {
    }

    public record DocumentView(UUID id, DocumentType type, String fileName, long sizeBytes, String status, Integer pageCount, boolean scanned) {
    }

    /** Where the words of a scanned page stand, as fractions of the page after showing it with this rotation. */
    public record ScanView(int rotation, List<TextRecogniser.Word> words) {
    }

    public record CaseDetail(CaseSummary summary, List<DocumentView> documents, List<ReviewNote> reviewNotes) {
    }

    public record CaseEvent(long id, CaseStatus status, String message, OffsetDateTime createdAt) {
    }

    private static final String SUMMARY = "SELECT id, title, status, failure_reason, created_at, expires_at FROM cases ";

    private final JdbcClient jdbc;
    private final JobQueue jobs;
    private final FileStorage files;
    private final JsonMapper json;
    private final TransactionTemplate transaction;
    private final boolean uploadsEnabled;

    CaseService(JdbcClient jdbc, JobQueue jobs, FileStorage files, JsonMapper json, TransactionTemplate transaction,
                AppProperties properties) {
        this.jdbc = jdbc;
        this.jobs = jobs;
        this.files = files;
        this.json = json;
        this.transaction = transaction;
        this.uploadsEnabled = properties.uploadsEnabled();
    }

    @Transactional
    public CaseSummary create(UUID userId, String title) {
        String name = title == null ? "" : title.strip();
        if (name.isEmpty() || name.length() > 100) {
            throw ApiException.badRequest("Title must be 1 to 100 characters");
        }
        // The lock stops parallel requests from slipping past the limit
        jdbc.sql("SELECT id FROM users WHERE id = ? FOR UPDATE").param(userId).query(UUID.class).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Sign in again"));
        if (jdbc.sql("SELECT count(*) FROM cases WHERE user_id = ?").param(userId).query(Integer.class).single() >= MAX_CASES) {
            throw ApiException.conflict("You can have up to " + MAX_CASES + " cases. Delete one first.");
        }
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO cases (id, user_id, title, expires_at) VALUES (?, ?, ?, now() + interval '30 days')")
                .params(id, userId, name).update();
        return summary(userId, id);
    }

    /** A ready-made case with the three synthetic documents and their data. */
    @Transactional
    public CaseSummary createDemo(UUID userId, AuditContext claim) {
        UUID id = create(userId, "Demo: room rent claim").id();
        insertDocument(id, DocumentType.BILL, "hospital-bill.pdf", FileStorage.demo("hospital-bill.pdf"));
        insertDocument(id, DocumentType.POLICY, "insurance-policy.pdf", FileStorage.demo("insurance-policy.pdf"));
        insertDocument(id, DocumentType.DECISION, "claim-decision.pdf", FileStorage.demo("claim-decision.pdf"));
        jdbc.sql("UPDATE cases SET claim = CAST(? AS jsonb) WHERE id = ?").params(json.writeValueAsString(claim), id).update();
        return summary(userId, id);
    }

    public List<CaseSummary> list(UUID userId) {
        return jdbc.sql(SUMMARY + "WHERE user_id = ? ORDER BY created_at DESC").param(userId).query(CaseSummary.class).list();
    }

    public CaseDetail get(UUID userId, UUID caseId) {
        return new CaseDetail(summary(userId, caseId), jdbc.sql("""
                SELECT id, type, file_name, size_bytes, status, page_count, EXISTS (
                    SELECT 1 FROM document_pages p WHERE p.document_id = documents.id AND p.scan IS NOT NULL) AS scanned
                FROM documents
                WHERE case_id = ? ORDER BY type""").param(caseId).query(DocumentView.class).list(), readNotes(caseId));
    }

    private CaseSummary summary(UUID userId, UUID caseId) {
        return jdbc.sql(SUMMARY + "WHERE id = ? AND user_id = ?").params(caseId, userId).query(CaseSummary.class)
                .optional().orElseThrow(ApiException::notFound);
    }

    /** Holds the case until the transaction ends, so its status cannot change underneath the caller. */
    private CaseStatus lock(UUID userId, UUID caseId) {
        return jdbc.sql("SELECT status FROM cases WHERE id = ? AND user_id = ? FOR UPDATE").params(caseId, userId)
                .query(CaseStatus.class).optional().orElseThrow(ApiException::notFound);
    }

    public void delete(UUID userId, UUID caseId) {
        List<String> keys = transaction.execute(tx -> {
            lock(userId, caseId);
            List<String> stored = storageKeys(caseId, null);
            jdbc.sql("DELETE FROM cases WHERE id = ?").param(caseId).update();
            return stored;
        });
        files.delete(keys);
    }

    /** Adds a document, or replaces the one of the same type. Earlier results no longer apply and are cleared. */
    public CaseDetail upload(UUID userId, boolean demoUser, UUID caseId, DocumentType type, MultipartFile file) throws IOException {
        if (demoUser || !uploadsEnabled) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Uploads are turned off in the demo");
        }
        if (summary(userId, caseId).status().busy()) {
            throw busy();
        }
        try (InputStream in = file.getInputStream()) {
            if (!Arrays.equals(in.readNBytes(5), "%PDF-".getBytes(StandardCharsets.US_ASCII))) {
                throw ApiException.badRequest("Only PDF files can be uploaded");
            }
        }
        FileStorage.Stored stored;
        try (InputStream in = file.getInputStream()) {
            stored = files.save(in);
        }
        List<String> replaced;
        try {
            replaced = transaction.execute(tx -> {
                if (lock(userId, caseId).busy()) {
                    throw busy();
                }
                List<String> old = storageKeys(caseId, type);
                jdbc.sql("DELETE FROM documents WHERE case_id = ? AND type = ?").params(caseId, type.name()).update();
                insertDocument(caseId, type, displayName(file.getOriginalFilename()), stored);
                jdbc.sql("UPDATE cases SET status = 'DRAFT', failure_reason = NULL, claim = NULL, report = NULL, review_notes = '[]' WHERE id = ?")
                        .param(caseId).update();
                return old;
            });
        } catch (RuntimeException e) {
            files.delete(List.of(stored.key()));
            throw e;
        }
        files.delete(replaced);
        return get(userId, caseId);
    }

    @Transactional
    public CaseSummary process(UUID userId, UUID caseId) {
        CaseStatus status = lock(userId, caseId);
        if (status != CaseStatus.DRAFT && status != CaseStatus.FAILED) {
            throw status.busy() ? busy() : ApiException.conflict("These documents have already been processed");
        }
        if (jdbc.sql("SELECT count(*) FROM documents WHERE case_id = ?").param(caseId).query(Integer.class).single()
                < DocumentType.values().length) {
            throw ApiException.conflict("Upload the bill, policy and claim decision first");
        }
        setStatus(caseId, CaseStatus.PROCESSING, null, "Waiting to start");
        jobs.enqueue(caseId, JobType.PROCESS);
        return summary(userId, caseId);
    }

    public Resource file(UUID userId, UUID caseId, UUID documentId) {
        summary(userId, caseId);
        Resource file = jdbc.sql("SELECT storage_key FROM documents WHERE id = ? AND case_id = ?").params(documentId, caseId)
                .query(String.class).optional().map(files::resource).orElseThrow(ApiException::notFound);
        if (!file.exists()) {
            throw ApiException.notFound();
        }
        return file;
    }

    /** Null when the page was not read from a scan. */
    public ScanView scan(UUID userId, UUID caseId, UUID documentId, int page) {
        summary(userId, caseId);
        return jdbc.sql("""
                SELECT p.scan::text FROM document_pages p JOIN documents d ON d.id = p.document_id
                WHERE d.id = ? AND d.case_id = ? AND p.page = ? AND p.scan IS NOT NULL""").params(documentId, caseId, page)
                .query(String.class).optional().map(s -> json.readValue(s, ScanView.class)).orElse(null);
    }

    /** The structured claim, or null before it has been extracted or entered. */
    public AuditContext claim(UUID userId, UUID caseId) {
        summary(userId, caseId);
        return readClaim(caseId);
    }

    @Transactional
    public void saveClaim(UUID userId, UUID caseId, AuditContext claim) {
        requireReviewable(lock(userId, caseId));
        jdbc.sql("UPDATE cases SET claim = CAST(? AS jsonb), report = NULL, review_notes = '[]' WHERE id = ?")
                .params(json.writeValueAsString(claim), caseId).update();
        setStatus(caseId, CaseStatus.NEEDS_REVIEW, null, "Claim details saved");
    }

    @Transactional
    public CaseSummary audit(UUID userId, UUID caseId) {
        requireReviewable(lock(userId, caseId));
        if (readClaim(caseId) == null) {
            throw ApiException.conflict("Add the claim details first");
        }
        setStatus(caseId, CaseStatus.AUDITING, null, "Checking the claim");
        jobs.enqueue(caseId, JobType.AUDIT);
        return summary(userId, caseId);
    }

    public AuditReport report(UUID userId, UUID caseId) {
        summary(userId, caseId);
        String report = jdbc.sql("SELECT report::text FROM cases WHERE id = ? AND report IS NOT NULL").param(caseId)
                .query(String.class).optional().orElseThrow(() -> ApiException.conflict("This case has no results yet"));
        return json.readValue(report, AuditReport.class);
    }

    public CaseStatus status(UUID userId, UUID caseId) {
        return summary(userId, caseId).status();
    }

    List<CaseEvent> eventsAfter(UUID caseId, long lastId) {
        return jdbc.sql("SELECT id, status, message, created_at FROM case_events WHERE case_id = ? AND id > ? ORDER BY id LIMIT 100")
                .params(caseId, lastId).query(CaseEvent.class).list();
    }

    AuditContext readClaim(UUID caseId) {
        return jdbc.sql("SELECT claim::text FROM cases WHERE id = ? AND claim IS NOT NULL").param(caseId)
                .query(String.class).optional().map(c -> json.readValue(c, AuditContext.class)).orElse(null);
    }

    private List<ReviewNote> readNotes(UUID caseId) {
        return List.of(json.readValue(jdbc.sql("SELECT review_notes::text FROM cases WHERE id = ?").param(caseId)
                .query(String.class).optional().orElse("[]"), ReviewNote[].class));
    }

    void saveExtraction(UUID caseId, Extraction extraction) {
        String claim = extraction.claim() == null ? null : json.writeValueAsString(extraction.claim());
        jdbc.sql("UPDATE cases SET claim = CAST(? AS jsonb), review_notes = CAST(? AS jsonb) WHERE id = ?")
                .params(Arrays.asList(claim, json.writeValueAsString(extraction.notes()), caseId)).update();
    }

    void saveReport(UUID caseId, AuditReport report) {
        jdbc.sql("UPDATE cases SET report = CAST(? AS jsonb) WHERE id = ?").params(json.writeValueAsString(report), caseId).update();
        setStatus(caseId, CaseStatus.READY, null, "Results are ready");
    }

    void setStatus(UUID caseId, CaseStatus status, String failureReason, String message) {
        jdbc.sql("UPDATE cases SET status = ?, failure_reason = ? WHERE id = ?")
                .params(Arrays.asList(status.name(), failureReason, caseId)).update();
        addEvent(caseId, status, message);
    }

    void addEvent(UUID caseId, CaseStatus status, String message) {
        jdbc.sql("INSERT INTO case_events (case_id, status, message) VALUES (?, ?, ?)")
                .params(caseId, status.name(), message).update();
    }

    private void insertDocument(UUID caseId, DocumentType type, String name, FileStorage.Stored stored) {
        jdbc.sql("INSERT INTO documents (id, case_id, type, file_name, storage_key, size_bytes, sha256) VALUES (?, ?, ?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), caseId, type.name(), name, stored.key(), stored.size(), stored.sha256()).update();
    }

    private List<String> storageKeys(UUID caseId, DocumentType type) {
        return jdbc.sql("SELECT storage_key FROM documents WHERE case_id = :id AND type = coalesce(CAST(:type AS text), type)")
                .param("id", caseId).param("type", type == null ? null : type.name()).query(String.class).list();
    }

    private static void requireReviewable(CaseStatus status) {
        if (status != CaseStatus.NEEDS_REVIEW && status != CaseStatus.READY) {
            throw status.busy() ? busy() : ApiException.conflict("Process the documents first");
        }
    }

    private static ApiException busy() {
        return ApiException.conflict("This case is being processed. Wait for it to finish.");
    }

    private static String displayName(String original) {
        String path = original == null ? "" : original;
        String name = path.substring(Math.max(path.lastIndexOf('/'), path.lastIndexOf('\\')) + 1).replaceAll("\\p{Cntrl}", "").strip();
        return name.isEmpty() ? "document.pdf" : name.substring(0, Math.min(name.length(), 120));
    }
}
