package com.claimsaathi.audit;

import java.math.BigDecimal;
import java.util.List;

/**
 * One result of a rule. amount is the sum in question, and zero unless status is LIKELY_ISSUE.
 * raiseWith says who can fix it: only insurer issues count towards the disputed amount.
 */
public record Finding(String ruleCode, int ruleVersion, Status status, Party raiseWith, BigDecimal amount,
                      String title, String calculation, PolicyClause clause, List<String> billItemIds) {

    public enum Status { LIKELY_ISSUE, NEEDS_INFO, LOOKS_CORRECT }

    public enum Party { INSURER, HOSPITAL }

    public Finding {
        billItemIds = List.copyOf(billItemIds);
    }
}
