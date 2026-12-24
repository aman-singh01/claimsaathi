package com.claimsaathi.cases;

import com.claimsaathi.extraction.ClaimExtractor;
import com.claimsaathi.extraction.Extraction;
import com.claimsaathi.extraction.ReviewNote;
import com.claimsaathi.jobs.JobHandler;
import com.claimsaathi.jobs.JobType;
import com.claimsaathi.policy.PolicyIndex;
import com.claimsaathi.shared.AppProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * Reads the text of each document, then the claim itself with AI. A case that already has claim
 * details, such as the demo, keeps them: that is how a host without a model shows saved results.
 */
@Component
class ProcessDocumentsJob implements JobHandler {
    record Source(UUID id, DocumentType type, String storageKey) {
    }

    private record Result(UUID documentId, DocumentType type, List<PdfText.Page> pages) {
    }

    private final JdbcClient jdbc;
    private final FileStorage files;
    private final CaseService cases;
    private final ClaimExtractor extractor;
    private final PolicyIndex policyIndex;
    private final TextRecogniser recogniser;
    private final JsonMapper json;
    private final boolean aiEnabled;

    ProcessDocumentsJob(JdbcClient jdbc, FileStorage files, CaseService cases, ClaimExtractor extractor,
                        PolicyIndex policyIndex, TextRecogniser recogniser, JsonMapper json, AppProperties properties) {
        this.jdbc = jdbc;
        this.files = files;
        this.cases = cases;
        this.extractor = extractor;
        this.policyIndex = policyIndex;
        this.recogniser = recogniser;
        this.json = json;
        this.aiEnabled = properties.aiEnabled();
    }

    @Override
    public JobType type() {
        return JobType.PROCESS;
    }

    @Override
    public Runnable prepare(UUID caseId) throws Exception {
        List<Result> results = new ArrayList<>();
        for (Source source : jdbc.sql("SELECT id, type, storage_key FROM documents WHERE case_id = ? ORDER BY type")
                .param(caseId).query(Source.class).list()) {
            cases.addEvent(caseId, CaseStatus.PROCESSING, "Reading the " + source.type().label());
            Path copy = Files.createTempFile("claimsaathi", ".pdf");
            try {
                files.copyTo(source.storageKey(), copy);
                results.add(new Result(source.id(), source.type(), PdfText.read(copy, source.type().label(), recogniser,
                        message -> cases.addEvent(caseId, CaseStatus.PROCESSING, message))));
            } finally {
                Files.deleteIfExists(copy);
            }
        }
        cases.addEvent(caseId, CaseStatus.PROCESSING, "Indexing the policy clauses");
        List<PolicyIndex.Entry> clauses = policyIndex.prepare(pages(results, DocumentType.POLICY).stream().map(ClaimExtractor.Page::text).toList());
        Extraction extraction = cases.readClaim(caseId) == null ? extract(caseId, results) : null;
        return () -> save(caseId, results, clauses, extraction);
    }

    private Extraction extract(UUID caseId, List<Result> results) {
        if (!aiEnabled) {
            return new Extraction(null, List.of(new ReviewNote("", "AI reading is turned off. Enter the claim details by hand.")));
        }
        return extractor.extract(caseId, new ClaimExtractor.Documents(pages(results, DocumentType.BILL),
                        pages(results, DocumentType.POLICY), pages(results, DocumentType.DECISION)),
                message -> cases.addEvent(caseId, CaseStatus.PROCESSING, message));
    }

    private static List<ClaimExtractor.Page> pages(List<Result> results, DocumentType type) {
        return results.stream().filter(r -> r.type() == type).findFirst().orElseThrow().pages().stream()
                .map(p -> new ClaimExtractor.Page(p.text(), p.scan() != null, p.scan() == null ? List.of() : p.scan().unsure())).toList();
    }

    private void save(UUID caseId, List<Result> results, List<PolicyIndex.Entry> clauses, Extraction extraction) {
        for (Result result : results) {
            jdbc.sql("DELETE FROM document_pages WHERE document_id = ?").param(result.documentId()).update();
            for (int i = 0; i < result.pages().size(); i++) {
                jdbc.sql("INSERT INTO document_pages (document_id, page, content, scan) VALUES (?, ?, ?, CAST(? AS jsonb))")
                        .params(Arrays.asList(result.documentId(), i + 1, result.pages().get(i).text(), words(result.pages().get(i)))).update();
            }
            boolean unread = result.pages().stream().anyMatch(p -> p.text().isEmpty());
            jdbc.sql("UPDATE documents SET status = ?, page_count = ? WHERE id = ?")
                    .params(unread ? "NEEDS_OCR" : "TEXT_READ", result.pages().size(), result.documentId()).update();
            if (result.type() == DocumentType.POLICY) {
                policyIndex.replace(result.documentId(), clauses);
            }
        }
        if (extraction != null) {
            cases.saveExtraction(caseId, extraction);
        }
        cases.setStatus(caseId, CaseStatus.NEEDS_REVIEW, null, "Documents read. Check the claim details.");
    }

    private String words(PdfText.Page page) {
        return page.scan() == null ? null : json.writeValueAsString(new CaseService.ScanView(page.rotation(), page.scan().words()));
    }

    @Override
    public void failed(UUID caseId, String reason) {
        cases.setStatus(caseId, CaseStatus.FAILED, reason, reason);
    }
}
