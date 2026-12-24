package com.claimsaathi.audit.rules;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditRule;
import com.claimsaathi.audit.BillItem;
import com.claimsaathi.audit.Finding;
import com.claimsaathi.audit.ItemCategory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Same charge, date and amount more than once. Repeats can be genuine, so this is a question for the hospital. */
@Component
@Order(2)
public class DuplicateChargeRule implements AuditRule {
    private record Key(ItemCategory category, String description, LocalDate date, BigDecimal amount) {
    }

    @Override public String code() { return "DUPLICATE_CHARGE"; }
    @Override public int version() { return 1; }
    @Override public Finding.Party raiseWith() { return Finding.Party.HOSPITAL; }

    @Override
    public List<Finding> evaluate(AuditContext context) {
        Map<Key, List<BillItem>> groups = new LinkedHashMap<>();
        for (BillItem item : context.items()) {
            if (item.amount().signum() > 0) {
                String description = item.description().strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
                groups.computeIfAbsent(new Key(item.category(), description, item.serviceDate(), item.amount()),
                        k -> new ArrayList<>()).add(item);
            }
        }
        List<Finding> findings = new ArrayList<>();
        groups.forEach((key, items) -> {
            if (items.size() < 2) {
                return;
            }
            List<String> ids = items.stream().map(BillItem::id).toList();
            String name = items.getFirst().description();
            if (key.date() == null) {
                findings.add(needsInfo("Possible repeat charge: " + name,
                        "%d entries of %s with no date to compare".formatted(items.size(), key.amount()), null, ids));
            } else {
                BigDecimal extra = key.amount().multiply(BigDecimal.valueOf(items.size() - 1L));
                findings.add(issue(extra, "Possible repeat charge: " + name,
                        "%d entries of %s on %s; %s if only one is valid"
                                .formatted(items.size(), key.amount(), key.date(), extra), null, ids));
            }
        });
        return findings.isEmpty()
                ? List.of(correct("No repeated charges found", "Compared item, date and amount", null, List.of()))
                : findings;
    }
}
