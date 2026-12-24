package com.claimsaathi.audit.rules;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditRule;
import com.claimsaathi.audit.Finding;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
@Order(1)
public class BillTotalMismatchRule implements AuditRule {
    @Override public String code() { return "BILL_TOTAL_MISMATCH"; }
    @Override public int version() { return 1; }
    @Override public Finding.Party raiseWith() { return Finding.Party.HOSPITAL; }

    @Override
    public List<Finding> evaluate(AuditContext context) {
        BigDecimal stated = context.statedBillTotal();
        BigDecimal added = context.billedTotal();
        if (stated == null) {
            return List.of(needsInfo("The bill total could not be read", "Items add up to " + added, null, List.of()));
        }
        String calculation = "Items add up to %s; the bill states %s".formatted(added, stated);
        return List.of(stated.compareTo(added) == 0
                ? correct("The bill adds up", calculation, null, List.of())
                : issue(stated.subtract(added).abs(), "The bill total does not match its items", calculation, null, List.of()));
    }
}
