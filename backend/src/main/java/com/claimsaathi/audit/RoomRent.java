package com.claimsaathi.audit;

import com.claimsaathi.shared.Money;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;

/** Room charge compared with the policy cap. Absent when the cap or number of days is unknown. */
public record RoomRent(BigDecimal billed, BigDecimal eligible, boolean singleDailyRate) {

    public static Optional<RoomRent> from(AuditContext context) {
        BigDecimal cap = context.policy().roomRentCapPerDay();
        List<BillItem> rooms = context.itemsIn(ItemCategory.ROOM);
        if (cap == null || rooms.isEmpty() || rooms.stream().anyMatch(r -> r.quantity() == null)) {
            return Optional.empty();
        }
        BigDecimal billed = Money.sum(rooms.stream().map(BillItem::amount).toList());
        if (!Money.isPositive(billed)) {
            return Optional.empty();
        }
        BigDecimal eligible = Money.sum(rooms.stream()
                .map(r -> Money.round(cap.multiply(r.quantity())).min(r.amount())).toList());
        long rates = rooms.stream()
                .map(r -> r.amount().divide(r.quantity(), 2, RoundingMode.HALF_UP)).distinct().count();
        return Optional.of(new RoomRent(billed, eligible, rates == 1));
    }

    public BigDecimal excess() {
        return billed.subtract(eligible);
    }

    /** The largest proportionate cut allowed on a charge: amount x excess / billed. */
    public BigDecimal proportionateCut(BigDecimal amount) {
        return amount.multiply(excess()).divide(billed, 2, RoundingMode.HALF_UP);
    }

    public String percentEligible() {
        return eligible.multiply(BigDecimal.valueOf(100)).divide(billed, 2, RoundingMode.HALF_UP)
                .stripTrailingZeros().toPlainString() + "%";
    }
}
