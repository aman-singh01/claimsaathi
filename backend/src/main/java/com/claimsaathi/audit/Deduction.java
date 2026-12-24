package com.claimsaathi.audit;

import com.claimsaathi.shared.InvalidClaimException;
import com.claimsaathi.shared.Money;

import java.math.BigDecimal;

/** An amount the insurer refused to pay. billItemId is null when the letter does not say which charge it relates to. */
public record Deduction(String id, String billItemId, BigDecimal amount, DeductionReason reason,
                        String reasonText, String citedClause) {
    public Deduction {
        if (id == null || id.isBlank() || reason == null) {
            throw new InvalidClaimException("deduction id and reason are required");
        }
        amount = Money.require(amount, "deduction amount");
    }

    public boolean hasCitedClause() {
        return citedClause != null && !citedClause.isBlank();
    }
}
