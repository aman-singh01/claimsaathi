package com.claimsaathi.audit;

import java.math.BigDecimal;
import java.util.List;

/** disputed sums only likely issues with the insurer; expected is what the insurer paid plus that amount. */
public record AuditReport(BigDecimal billed, BigDecimal deducted, BigDecimal paid, BigDecimal disputed,
                          BigDecimal expected, List<Finding> findings) {
}
