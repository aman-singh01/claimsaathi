package com.claimsaathi.audit.rules;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditRule;
import com.claimsaathi.audit.Deduction;
import com.claimsaathi.audit.DeductionReason;
import com.claimsaathi.audit.Finding;
import com.claimsaathi.shared.Money;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * No reason at all is an issue. A reason without a clause only needs more information: other rules
 * may already dispute that amount, so counting it here would count it twice.
 */
@Component
@Order(5)
public class UnexplainedDeductionRule implements AuditRule {
    @Override public String code() { return "UNEXPLAINED_DEDUCTION"; }
    @Override public int version() { return 1; }
    @Override public Finding.Party raiseWith() { return Finding.Party.INSURER; }

    @Override
    public List<Finding> evaluate(AuditContext context) {
        List<Deduction> all = context.deductions().stream().filter(d -> Money.isPositive(d.amount())).toList();
        if (all.isEmpty()) {
            return List.of();
        }
        List<Deduction> noReason = all.stream().filter(d -> d.reason() == DeductionReason.NOT_STATED).toList();
        List<Deduction> noClause = all.stream()
                .filter(d -> d.reason() != DeductionReason.NOT_STATED && !d.hasCitedClause()).toList();
        List<Finding> findings = new ArrayList<>();
        if (!noReason.isEmpty()) {
            BigDecimal amount = Money.sum(noReason.stream().map(Deduction::amount).toList());
            findings.add(issue(amount, "Deducted without a reason",
                    "%d deductions with no reason, total %s".formatted(noReason.size(), amount), null, ids(noReason)));
        }
        if (!noClause.isEmpty()) {
            findings.add(needsInfo("Ask the insurer which clause it relied on",
                    "%d deductions give a reason but no policy clause".formatted(noClause.size()), null, ids(noClause)));
        }
        return findings.isEmpty()
                ? List.of(correct("Every deduction gives a reason and a clause",
                        all.size() + " deductions checked", null, List.of()))
                : findings;
    }

    private static List<String> ids(List<Deduction> deductions) {
        return deductions.stream().map(Deduction::billItemId).filter(id -> id != null).distinct().toList();
    }
}
