package com.claimsaathi.audit;

import com.claimsaathi.shared.InvalidClaimException;
import com.claimsaathi.shared.Money;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Everything the rules may look at. Consistent once constructed. */
public record AuditContext(BigDecimal statedBillTotal, List<BillItem> items, List<Deduction> deductions,
                           PolicyTerms policy) {
    private static final int MAX_ROWS = 1000;

    public AuditContext {
        if (items == null || items.isEmpty() || policy == null) {
            throw new InvalidClaimException("bill items and policy are required");
        }
        deductions = deductions == null ? List.of() : deductions;
        if (items.size() > MAX_ROWS || deductions.size() > MAX_ROWS) {
            throw new InvalidClaimException("a claim can have at most " + MAX_ROWS + " items and deductions");
        }
        if (items.stream().anyMatch(Objects::isNull) || deductions.stream().anyMatch(Objects::isNull)) {
            throw new InvalidClaimException("items and deductions must not contain empty entries");
        }
        items = List.copyOf(items);
        deductions = List.copyOf(deductions);
        if (statedBillTotal != null) {
            statedBillTotal = Money.require(statedBillTotal, "stated bill total");
        }
        checkReferences(items, deductions);
    }

    private static void checkReferences(List<BillItem> items, List<Deduction> deductions) {
        Map<String, BigDecimal> remaining = new HashMap<>();
        for (BillItem item : items) {
            if (remaining.put(item.id(), item.amount()) != null) {
                throw new InvalidClaimException("duplicate bill item id: " + item.id());
            }
        }
        HashSet<String> deductionIds = new HashSet<>();
        for (Deduction d : deductions) {
            if (!deductionIds.add(d.id())) {
                throw new InvalidClaimException("duplicate deduction id: " + d.id());
            }
            if (d.billItemId() == null) {
                continue;
            }
            BigDecimal left = remaining.get(d.billItemId());
            if (left == null) {
                throw new InvalidClaimException("deduction " + d.id() + " refers to an unknown bill item");
            }
            left = left.subtract(d.amount());
            if (left.signum() < 0) {
                throw new InvalidClaimException("deductions exceed the amount of bill item " + d.billItemId());
            }
            remaining.put(d.billItemId(), left);
        }
        if (totalOf(deductions).compareTo(Money.sum(items.stream().map(BillItem::amount).toList())) > 0) {
            throw new InvalidClaimException("deductions exceed the bill");
        }
    }

    private static BigDecimal totalOf(List<Deduction> deductions) {
        return Money.sum(deductions.stream().map(Deduction::amount).toList());
    }

    public BigDecimal billedTotal() {
        return Money.sum(items.stream().map(BillItem::amount).toList());
    }

    public BigDecimal deductedTotal() {
        return totalOf(deductions);
    }

    public Optional<BillItem> itemFor(Deduction deduction) {
        return items.stream().filter(i -> i.id().equals(deduction.billItemId())).findFirst();
    }

    public List<BillItem> itemsIn(ItemCategory category) {
        return items.stream().filter(i -> i.category() == category).toList();
    }

    public List<Deduction> deductionsFor(DeductionReason reason) {
        return deductions.stream().filter(d -> d.reason() == reason).toList();
    }
}
