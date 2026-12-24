package com.claimsaathi.audit;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/** Short builders for test claims. */
public final class Claims {
    public static final LocalDate DAY = LocalDate.of(2026, 11, 2);
    public static final PolicyClause ROOM = new PolicyClause("4.1", 2, "Room cap");
    public static final PolicyClause RATIO = new PolicyClause("4.2", 2, "Proportionate deduction");

    private Claims() {
    }

    public static BigDecimal rs(String amount) {
        return new BigDecimal(amount);
    }

    public static BillItem item(String id, ItemCategory category, String amount) {
        return new BillItem(id, category, id, DAY, BigDecimal.ONE, rs(amount));
    }

    public static BillItem room(String id, int days, String amount) {
        return new BillItem(id, ItemCategory.ROOM, id, DAY, BigDecimal.valueOf(days), rs(amount));
    }

    public static Deduction cut(String id, String itemId, DeductionReason reason, String amount) {
        return new Deduction(id, itemId, rs(amount), reason, "reason", "4.2");
    }

    public static PolicyTerms policy(String cap) {
        return new PolicyTerms(cap == null ? null : rs(cap), ROOM, Set.of(ItemCategory.DOCTOR),
                Set.of(ItemCategory.PHARMACY), RATIO);
    }

    public static AuditContext claim(PolicyTerms policy, List<BillItem> items, Deduction... cuts) {
        return new AuditContext(null, items, List.of(cuts), policy);
    }
}
