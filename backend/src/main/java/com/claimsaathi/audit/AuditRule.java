package com.claimsaathi.audit;

import com.claimsaathi.shared.Money;

import java.math.BigDecimal;
import java.util.List;

/**
 * A single deterministic check. If an input it needs is missing it reports NEEDS_INFO and never
 * guesses. It returns nothing when it does not apply to the claim.
 */
public interface AuditRule {
    String code();

    /** Increase when the logic changes, so stored findings can be traced to the logic that made them. */
    int version();

    Finding.Party raiseWith();

    List<Finding> evaluate(AuditContext context);

    default Finding issue(BigDecimal amount, String title, String calculation, PolicyClause clause, List<String> items) {
        return new Finding(code(), version(), Finding.Status.LIKELY_ISSUE, raiseWith(), amount, title, calculation, clause, items);
    }

    default Finding needsInfo(String title, String calculation, PolicyClause clause, List<String> items) {
        return new Finding(code(), version(), Finding.Status.NEEDS_INFO, raiseWith(), Money.ZERO, title, calculation, clause, items);
    }

    default Finding correct(String title, String calculation, PolicyClause clause, List<String> items) {
        return new Finding(code(), version(), Finding.Status.LOOKS_CORRECT, raiseWith(), Money.ZERO, title, calculation, clause, items);
    }
}
