package com.claimsaathi.audit.web;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditEngine;
import com.claimsaathi.audit.AuditReport;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AuditController {
    private final AuditEngine engine;

    AuditController(AuditEngine engine) {
        this.engine = engine;
    }

    @PostMapping("/api/audit")
    AuditReport audit(@RequestBody AuditContext context) {
        return engine.audit(context);
    }
}
