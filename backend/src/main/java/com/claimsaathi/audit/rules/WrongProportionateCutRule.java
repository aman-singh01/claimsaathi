package com.claimsaathi.audit.rules;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditRule;
import com.claimsaathi.audit.BillItem;
import com.claimsaathi.audit.Deduction;
import com.claimsaathi.audit.DeductionReason;
import com.claimsaathi.audit.Finding;
import com.claimsaathi.audit.PolicyClause;
import com.claimsaathi.audit.PolicyTerms;
import com.claimsaathi.audit.RoomRent;
import com.claimsaathi.shared.Money;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Checks charges that were scaled down because the room was above the cap: protected charges must
 * not be cut at all, and reducible ones only by the room ratio. Several cuts on one bill item are
 * judged together, so splitting a cut cannot hide an excess.
 */
@Component
@Order(4)
public class WrongProportionateCutRule implements AuditRule {
    /** Insurers may round each line to a whole rupee. */
    private static final BigDecimal ROUNDING_TOLERANCE = BigDecimal.ONE;

    @Override public String code() { return "WRONG_PROPORTIONATE_CUT"; }
    @Override public int version() { return 1; }
    @Override public Finding.Party raiseWith() { return Finding.Party.INSURER; }

    @Override
    public List<Finding> evaluate(AuditContext context) {
        List<Deduction> cuts = context.deductionsFor(DeductionReason.PROPORTIONATE);
        if (cuts.isEmpty()) {
            return List.of();
        }
        PolicyTerms policy = context.policy();
        PolicyClause clause = policy.proportionateClause();
        if (clause == null) {
            return List.of(needsInfo("Proportionate deductions could not be checked",
                    "The policy clause on proportionate deduction was not found", null, itemIds(cuts)));
        }

        Map<BillItem, BigDecimal> cutByItem = new LinkedHashMap<>();
        List<String> unclear = new ArrayList<>();
        boolean unlinked = false;
        for (Deduction cut : cuts) {
            Optional<BillItem> item = context.itemFor(cut);
            if (item.isPresent()) {
                cutByItem.merge(item.get(), cut.amount(), BigDecimal::add);
            } else {
                unlinked = true;
            }
        }

        Optional<RoomRent> rent = RoomRent.from(context).filter(RoomRent::singleDailyRate);
        BigDecimal protectedCut = Money.ZERO;
        BigDecimal excessCut = Money.ZERO;
        List<String> protectedIds = new ArrayList<>();
        List<String> excessIds = new ArrayList<>();
        List<String> fine = new ArrayList<>();
        for (Map.Entry<BillItem, BigDecimal> entry : cutByItem.entrySet()) {
            BillItem item = entry.getKey();
            BigDecimal cut = entry.getValue();
            if (policy.protectedCategories().contains(item.category())) {
                if (Money.isPositive(cut)) {
                    protectedCut = protectedCut.add(cut);
                    protectedIds.add(item.id());
                }
            } else if (policy.reducibleCategories().contains(item.category()) && rent.isPresent()) {
                BigDecimal extra = cut.subtract(rent.get().proportionateCut(item.amount()));
                if (extra.compareTo(ROUNDING_TOLERANCE) > 0) {
                    excessCut = excessCut.add(extra);
                    excessIds.add(item.id());
                } else {
                    fine.add(item.id());
                }
            } else {
                unclear.add(item.id());
            }
        }

        String ratio = rent.map(RoomRent::percentEligible).orElse("unknown");
        List<Finding> findings = new ArrayList<>();
        if (!protectedIds.isEmpty()) {
            findings.add(issue(protectedCut, "Protected charges were reduced",
                    "%s was cut from %d charges the policy protects; the allowed cut is 0.00"
                            .formatted(protectedCut, protectedIds.size()), clause, protectedIds));
        }
        if (!excessIds.isEmpty()) {
            findings.add(issue(excessCut, "Charges were reduced by more than the room ratio",
                    "Covered share of room rent is %s; %s was cut beyond that".formatted(ratio, excessCut), clause, excessIds));
        }
        if (!unclear.isEmpty() || unlinked) {
            findings.add(needsInfo("Some proportionate deductions need checking",
                    "The policy wording, room rate or related charge is unclear", clause, unclear));
        }
        if (!fine.isEmpty()) {
            findings.add(correct("These charges were reduced by the allowed ratio",
                    "Covered share of room rent is " + ratio, clause, fine));
        }
        return findings;
    }

    private static List<String> itemIds(List<Deduction> cuts) {
        return cuts.stream().map(Deduction::billItemId).filter(id -> id != null).distinct().toList();
    }
}
