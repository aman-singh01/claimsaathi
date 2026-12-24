package com.claimsaathi.audit;

import com.claimsaathi.shared.InvalidClaimException;
import com.claimsaathi.shared.Money;

import java.math.BigDecimal;
import java.util.Set;

/**
 * Limits read from the user's own policy. A null cap or clause means it was not found, which is
 * different from "no limit": rules must ask for more information instead of assuming.
 * Categories in neither set are ones the policy does not clearly address.
 */
public record PolicyTerms(BigDecimal roomRentCapPerDay, PolicyClause roomRentClause,
                          Set<ItemCategory> reducibleCategories, Set<ItemCategory> protectedCategories,
                          PolicyClause proportionateClause) {
    public PolicyTerms {
        if (roomRentCapPerDay != null) {
            roomRentCapPerDay = Money.require(roomRentCapPerDay, "room rent cap");
        }
        reducibleCategories = reducibleCategories == null ? Set.of() : Set.copyOf(reducibleCategories);
        protectedCategories = protectedCategories == null ? Set.of() : Set.copyOf(protectedCategories);
        if (reducibleCategories.stream().anyMatch(protectedCategories::contains)) {
            throw new InvalidClaimException("a category cannot be both reducible and protected");
        }
    }
}
