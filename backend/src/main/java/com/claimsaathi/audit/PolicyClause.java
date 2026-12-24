package com.claimsaathi.audit;

import com.claimsaathi.shared.InvalidClaimException;

/** Exact wording from the policy, with the page it was found on. */
public record PolicyClause(String section, int page, String quote) {
    public PolicyClause {
        if (section == null || section.isBlank() || quote == null || quote.isBlank() || page < 1) {
            throw new InvalidClaimException("policy clause needs a section, page and quote");
        }
    }
}
