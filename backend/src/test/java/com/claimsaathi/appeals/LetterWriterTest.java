package com.claimsaathi.appeals;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditEngine;
import com.claimsaathi.audit.BillItem;
import com.claimsaathi.audit.Deduction;
import com.claimsaathi.audit.DeductionReason;
import com.claimsaathi.audit.ItemCategory;
import com.claimsaathi.audit.rules.DuplicateChargeRule;
import com.claimsaathi.audit.rules.RoomRentLimitRule;
import com.claimsaathi.audit.rules.UnexplainedDeductionRule;
import com.claimsaathi.audit.rules.WrongProportionateCutRule;
import com.claimsaathi.shared.Money;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.claimsaathi.audit.Claims.DAY;
import static com.claimsaathi.audit.Claims.claim;
import static com.claimsaathi.audit.Claims.cut;
import static com.claimsaathi.audit.Claims.item;
import static com.claimsaathi.audit.Claims.policy;
import static com.claimsaathi.audit.Claims.room;
import static com.claimsaathi.audit.Claims.rs;
import static org.assertj.core.api.Assertions.assertThat;

class LetterWriterTest {
    private static final AuditEngine ENGINE = new AuditEngine(List.of(new DuplicateChargeRule(), new RoomRentLimitRule(),
            new WrongProportionateCutRule(), new UnexplainedDeductionRule()));

    private static Optional<String> letter(AuditContext claim) {
        return LetterWriter.write(claim, ENGINE.audit(claim));
    }

    @Test
    void groupsRupeesTheIndianWay() {
        assertThat(List.of("0", "999", "1200", "28500", "164000", "12345678.50")).map(a -> Money.rupees(rs(a)))
                .containsExactly("Rs. 0", "Rs. 999", "Rs. 1,200", "Rs. 28,500", "Rs. 1,64,000", "Rs. 1,23,45,678.50");
    }

    @Test
    void coversEveryKindOfDisputeAndAddsUp() {
        // Room covered at 50%: 1000 too much room rent, 100 too much from the doctor, 300 protected, 70 unexplained
        String letter = letter(claim(policy("5000"),
                List.of(room("room", 1, "10000"), item("surgeon", ItemCategory.DOCTOR, "1000"),
                        item("medicines", ItemCategory.PHARMACY, "900"), item("misc", ItemCategory.OTHER, "500")),
                cut("a", "room", DeductionReason.ROOM_RENT_LIMIT, "6000"), cut("b", "surgeon", DeductionReason.PROPORTIONATE, "600"),
                cut("c", "medicines", DeductionReason.PROPORTIONATE, "300"), cut("d", "misc", DeductionReason.NOT_STATED, "70")))
                .orElseThrow();
        assertThat(letter).contains("review claim deductions of Rs. 1,470",
                "1. Room rent: Rs. 1,000", "deducted Rs. 6,000 for room rent. By the policy limit, at most Rs. 5,000",
                "2. Charges the policy protects: Rs. 300", "- medicines: Rs. 300 deducted",
                "3. Charges reduced by too much: Rs. 100", "- surgeon: Rs. 600 deducted", "covers 50% of the room rent",
                "4. Deductions without a reason: Rs. 70", "- misc: Rs. 70 deducted",
                "Policy clause 4.2 (page 2) says: \"Proportionate deduction\"");
        assertThat(LetterWriter.BLANKS).allMatch(blank -> letter.contains("[" + blank + "]"));
    }

    @Test
    void anExcessWithinTheRoomCapIsNotCalledProtected() {
        assertThat(letter(claim(policy("5000"), List.of(room("room", 1, "4000"), item("surgeon", ItemCategory.DOCTOR, "1000")),
                cut("b", "surgeon", DeductionReason.PROPORTIONATE, "600"))).orElseThrow())
                .contains("1. Charges reduced by too much: Rs. 600", "covers 100% of the room rent").doesNotContain("protects");
    }

    @Test
    void asksForAnExplanationWithoutDisputingWhenDetailsAreMissing() {
        String letter = letter(claim(policy(null), List.of(room("room", 1, "10000"), item("surgeon", ItemCategory.DOCTOR, "1000")),
                cut("a", "room", DeductionReason.ROOM_RENT_LIMIT, "5000"),
                new Deduction("b", null, rs("40"), DeductionReason.PROPORTIONATE, "reason", null))).orElseThrow();
        assertThat(letter).contains("Subject: Request to explain", "You deducted Rs. 5,000 for room rent. Please send me",
                "- A deduction not linked to a charge: Rs. 40 deducted", "3. Deductions without a policy clause")
                .doesNotContain("Please pay");
    }

    @Test
    void writesNothingWhenOnlyTheHospitalHasQuestionsToAnswer() {
        assertThat(letter(claim(policy("5000"), List.of(item("x", ItemCategory.OTHER, "10"),
                new BillItem("y", ItemCategory.OTHER, "x", DAY, rs("1"), rs("10"))))))
                .isEmpty();
    }

    @Test
    void shortensVeryLongLists() {
        List<BillItem> items = new ArrayList<>();
        Deduction[] cuts = new Deduction[35];
        for (int i = 0; i < cuts.length; i++) {
            items.add(item("i" + i, ItemCategory.OTHER, "100"));
            cuts[i] = cut("d" + i, "i" + i, DeductionReason.NOT_STATED, "10");
        }
        assertThat(letter(claim(policy("5000"), items, cuts)).orElseThrow())
                .contains("- i29: Rs. 10 deducted", "- 5 more charges: Rs. 50 deducted").doesNotContain("- i30:");
    }
}
