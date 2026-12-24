package com.claimsaathi.audit;

import com.claimsaathi.shared.Money;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/** Runs every rule. Rules must not dispute the same deduction twice, because their amounts are added up. */
@Service
public class AuditEngine {
    private final List<AuditRule> rules;

    public AuditEngine(List<AuditRule> rules) {
        this.rules = List.copyOf(rules);
    }

    public AuditReport audit(AuditContext context) {
        List<Finding> findings = rules.stream().flatMap(rule -> rule.evaluate(context).stream()).toList();
        BigDecimal disputed = Money.sum(findings.stream()
                .filter(f -> f.status() == Finding.Status.LIKELY_ISSUE && f.raiseWith() == Finding.Party.INSURER)
                .map(Finding::amount).toList());
        BigDecimal paid = context.billedTotal().subtract(context.deductedTotal());
        return new AuditReport(context.billedTotal(), context.deductedTotal(), paid, disputed, paid.add(disputed), findings);
    }
}
