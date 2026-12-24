package com.claimsaathi.cases;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditReport;
import com.claimsaathi.identity.AuthService;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/cases")
class CaseController {
    record NewCase(String title) {
    }

    private final CaseService cases;
    private final CaseEventStream stream;

    CaseController(CaseService cases, CaseEventStream stream) {
        this.cases = cases;
        this.stream = stream;
    }

    private static UUID user(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CaseService.CaseSummary create(@AuthenticationPrincipal Jwt jwt, @RequestBody NewCase body) {
        return cases.create(user(jwt), body.title());
    }

    @GetMapping
    List<CaseService.CaseSummary> list(@AuthenticationPrincipal Jwt jwt) {
        return cases.list(user(jwt));
    }

    @GetMapping("/{id}")
    CaseService.CaseDetail get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return cases.get(user(jwt), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        cases.delete(user(jwt), id);
    }

    @PostMapping(path = "/{id}/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    CaseService.CaseDetail upload(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                  @RequestParam DocumentType type, @RequestParam MultipartFile file) throws IOException {
        return cases.upload(user(jwt), AuthService.DEMO.equals(jwt.getClaimAsString("role")), id, type, file);
    }

    @GetMapping("/{id}/documents/{documentId}/file")
    ResponseEntity<Resource> file(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID documentId) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF).body(cases.file(user(jwt), id, documentId));
    }

    @GetMapping("/{id}/documents/{documentId}/pages/{page}/scan")
    ResponseEntity<CaseService.ScanView> scan(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID documentId,
                                              @PathVariable int page) {
        CaseService.ScanView scan = cases.scan(user(jwt), id, documentId, page);
        return scan == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(scan);
    }

    @PostMapping("/{id}/process")
    @ResponseStatus(HttpStatus.ACCEPTED)
    CaseService.CaseSummary process(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return cases.process(user(jwt), id);
    }

    @GetMapping(path = "/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter events(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                      @RequestHeader(name = "Last-Event-ID", defaultValue = "0") long lastEventId) {
        return stream.open(user(jwt), id, lastEventId);
    }

    @GetMapping("/{id}/extraction")
    ResponseEntity<AuditContext> claim(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        AuditContext claim = cases.claim(user(jwt), id);
        return claim == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(claim);
    }

    @PutMapping("/{id}/extraction")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void saveClaim(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @RequestBody AuditContext claim) {
        cases.saveClaim(user(jwt), id, claim);
    }

    @PostMapping("/{id}/audit")
    @ResponseStatus(HttpStatus.ACCEPTED)
    CaseService.CaseSummary audit(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return cases.audit(user(jwt), id);
    }

    @GetMapping("/{id}/findings")
    AuditReport findings(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return cases.report(user(jwt), id);
    }
}
