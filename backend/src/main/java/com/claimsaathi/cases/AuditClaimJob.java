package com.claimsaathi.cases;

import com.claimsaathi.audit.AuditEngine;
import com.claimsaathi.audit.AuditReport;
import com.claimsaathi.jobs.JobHandler;
import com.claimsaathi.jobs.JobType;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
class AuditClaimJob implements JobHandler {
    private final CaseService cases;
    private final AuditEngine engine;

    AuditClaimJob(CaseService cases, AuditEngine engine) {
        this.cases = cases;
        this.engine = engine;
    }

    @Override
    public JobType type() {
        return JobType.AUDIT;
    }

    @Override
    public Runnable prepare(UUID caseId) {
        AuditReport report = engine.audit(cases.readClaim(caseId));
        return () -> cases.saveReport(caseId, report);
    }

    @Override
    public void failed(UUID caseId, String reason) {
        cases.setStatus(caseId, CaseStatus.FAILED, reason, reason);
    }
}
