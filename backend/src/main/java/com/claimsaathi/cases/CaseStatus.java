package com.claimsaathi.cases;

public enum CaseStatus {
    DRAFT, PROCESSING, NEEDS_REVIEW, AUDITING, READY, FAILED;

    /** A background job owns the case; nothing else may change it. */
    public boolean busy() {
        return this == PROCESSING || this == AUDITING;
    }
}
