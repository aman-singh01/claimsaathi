package com.claimsaathi.demo;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditEngine;
import com.claimsaathi.audit.AuditReport;
import com.claimsaathi.cases.CaseService;
import com.claimsaathi.identity.AuthCookies;
import com.claimsaathi.identity.AuthService;
import com.claimsaathi.shared.AppProperties;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The built-in synthetic claim, audited live by the same engine as any other claim. */
@RestController
@RequestMapping("/api/demo")
class DemoController {
    record DemoSession(String accessToken, long expiresInSeconds, UUID caseId) {
    }

    /** What the website may offer here. Without uploads there is no use for an account. */
    record Settings(boolean uploadsEnabled, String sourceUrl) {
    }

    private final DemoCase demoCase;
    private final AuditEngine engine;
    private final AuthService auth;
    private final AuthCookies cookies;
    private final CaseService cases;
    private final Settings settings;

    DemoController(DemoCase demoCase, AuditEngine engine, AuthService auth, AuthCookies cookies, CaseService cases,
                   AppProperties properties) {
        this.demoCase = demoCase;
        this.engine = engine;
        this.auth = auth;
        this.cookies = cookies;
        this.cases = cases;
        String source = properties.sourceUrl();
        this.settings = new Settings(properties.uploadsEnabled(), source != null && source.startsWith("https://") ? source : null);
    }

    /** Starts a private demo without signing up. */
    @PostMapping
    ResponseEntity<DemoSession> start() {
        AuthService.Tokens tokens = auth.createDemoUser();
        UUID caseId = cases.createDemo(tokens.userId(), demoCase.context()).id();
        return ResponseEntity.status(201).header(HttpHeaders.SET_COOKIE, cookies.issue(tokens))
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(new DemoSession(tokens.accessToken(), tokens.expiresInSeconds(), caseId));
    }

    @GetMapping("/settings")
    Settings settings() {
        return settings;
    }

    @GetMapping("/case")
    AuditContext demoCase() {
        return demoCase.context();
    }

    @GetMapping("/report")
    AuditReport report() {
        return engine.audit(demoCase.context());
    }
}
