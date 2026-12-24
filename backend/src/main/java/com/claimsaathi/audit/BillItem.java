package com.claimsaathi.audit;

import com.claimsaathi.shared.InvalidClaimException;
import com.claimsaathi.shared.Money;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One line of the hospital bill. For rooms, quantity is the number of days; date and quantity may be unknown. */
public record BillItem(String id, ItemCategory category, String description, LocalDate serviceDate,
                       BigDecimal quantity, BigDecimal amount) {
    public BillItem {
        if (id == null || id.isBlank()) {
            throw new InvalidClaimException("bill item id is required");
        }
        if (category == null || description == null || description.isBlank()) {
            throw new InvalidClaimException("bill item category and description are required");
        }
        amount = Money.require(amount, "bill item amount");
        if (quantity != null && !Money.isPositive(Money.requireDecimal(quantity, "bill item quantity", 3))) {
            throw new InvalidClaimException("bill item quantity must be more than zero");
        }
    }
}
