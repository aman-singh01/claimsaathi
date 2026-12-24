package com.claimsaathi.audit.rules;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.BillItem;
import com.claimsaathi.audit.Deduction;
import com.claimsaathi.audit.DeductionReason;
import com.claimsaathi.audit.Finding.Status;
import com.claimsaathi.audit.ItemCategory;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static com.claimsaathi.audit.Claims.*;
import static org.assertj.core.api.Assertions.assertThat;

class BillRulesTest {
    private static AuditContext bill(String stated, BillItem... items) {
        return new AuditContext(stated == null ? null : rs(stated), List.of(items), List.of(), policy("5000"));
    }

    private static BillItem test(String id, String name, LocalDate date, String amount) {
        return new BillItem(id, ItemCategory.DIAGNOSTICS, name, date, BigDecimal.ONE, rs(amount));
    }

    @Test
    void comparesStatedTotalWithItems() {
        var rule = new BillTotalMismatchRule();
        var item = item("a", ItemCategory.PHARMACY, "100.10");
        assertThat(rule.evaluate(bill("100.1", item)).getFirst().status()).isEqualTo(Status.LOOKS_CORRECT);
        assertThat(rule.evaluate(bill(null, item)).getFirst().status()).isEqualTo(Status.NEEDS_INFO);
        for (String stated : List.of("100.11", "100.09")) {
            var finding = rule.evaluate(bill(stated, item)).getFirst();
            assertThat(finding.status()).isEqualTo(Status.LIKELY_ISSUE);
            assertThat(finding.amount()).isEqualByComparingTo("0.01");
        }
    }

    @Test
    void countsOnlyTheExtraCopiesOfARepeatedCharge() {
        var finding = new DuplicateChargeRule().evaluate(bill(null, test("1", "Blood  Count", DAY, "500"),
                test("2", "blood count ", DAY, "500.00"), test("3", "Blood count", DAY, "500"))).getFirst();
        assertThat(finding.status()).isEqualTo(Status.LIKELY_ISSUE);
        assertThat(finding.amount()).isEqualByComparingTo("1000");
        assertThat(finding.billItemIds()).containsExactly("1", "2", "3");
    }

    @Test
    void differentDateOrAmountIsNotARepeat() {
        assertThat(new DuplicateChargeRule().evaluate(bill(null, test("1", "Scan", DAY, "500"),
                test("2", "Scan", DAY.plusDays(1), "500"), test("3", "Scan", DAY, "501"))))
                .singleElement().satisfies(f -> assertThat(f.status()).isEqualTo(Status.LOOKS_CORRECT));
    }

    @Test
    void undatedRepeatNeedsInfo() {
        assertThat(new DuplicateChargeRule().evaluate(bill(null, test("1", "Scan", null, "500"),
                test("2", "Scan", null, "500"))).getFirst().status()).isEqualTo(Status.NEEDS_INFO);
    }

    @Test
    void separatesMissingReasonFromMissingClause() {
        var context = claim(policy("5000"), List.of(item("a", ItemCategory.OTHER, "1000")),
                new Deduction("1", "a", rs("100"), DeductionReason.NOT_STATED, null, null),
                new Deduction("2", "a", rs("200"), DeductionReason.OTHER, "Not payable", " "));
        var findings = new UnexplainedDeductionRule().evaluate(context);
        assertThat(findings).extracting(f -> f.status()).containsExactly(Status.LIKELY_ISSUE, Status.NEEDS_INFO);
        assertThat(findings.getFirst().amount()).isEqualByComparingTo("100");
    }
}
