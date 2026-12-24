package com.claimsaathi.audit.rules;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditRule;
import com.claimsaathi.audit.BillItem;
import com.claimsaathi.audit.Deduction;
import com.claimsaathi.audit.DeductionReason;
import com.claimsaathi.audit.Finding;
import com.claimsaathi.audit.ItemCategory;
import com.claimsaathi.audit.PolicyClause;
import com.claimsaathi.audit.RoomRent;
import com.claimsaathi.shared.Money;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

/** Was more room rent deducted than the policy cap allows? */
@Component
@Order(3)
public class RoomRentLimitRule implements AuditRule {
    @Override public String code() { return "ROOM_RENT_LIMIT"; }
    @Override public int version() { return 1; }
    @Override public Finding.Party raiseWith() { return Finding.Party.INSURER; }

    @Override
    public List<Finding> evaluate(AuditContext context) {
        List<Deduction> cuts = context.deductionsFor(DeductionReason.ROOM_RENT_LIMIT);
        if (cuts.isEmpty()) {
            return List.of();
        }
        List<String> rooms = context.itemsIn(ItemCategory.ROOM).stream().map(BillItem::id).toList();
        PolicyClause clause = context.policy().roomRentClause();
        BigDecimal deducted = Money.sum(cuts.stream().map(Deduction::amount).toList());
        Optional<RoomRent> rent = RoomRent.from(context);
        if (rent.isEmpty() || clause == null) {
            return List.of(needsInfo("The room rent deduction could not be checked",
                    "Need the policy's daily cap, its clause and the number of days", clause, rooms));
        }
        BigDecimal allowed = rent.get().excess();
        String calculation = "Billed %s, covered up to %s, so at most %s can be deducted; insurer deducted %s"
                .formatted(rent.get().billed(), rent.get().eligible(), allowed, deducted);
        BigDecimal extra = deducted.subtract(allowed);
        return List.of(Money.isPositive(extra)
                ? issue(extra, "Too much room rent was deducted", calculation, clause, rooms)
                : correct("The room rent deduction is within the policy limit", calculation, clause, rooms));
    }
}
