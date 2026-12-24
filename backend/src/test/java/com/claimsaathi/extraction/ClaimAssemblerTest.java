package com.claimsaathi.extraction;

import com.claimsaathi.audit.DeductionReason;
import com.claimsaathi.audit.ItemCategory;
import com.claimsaathi.extraction.ModelAnswers.BillPage;
import com.claimsaathi.extraction.ModelAnswers.BillRow;
import com.claimsaathi.extraction.ModelAnswers.DecisionPage;
import com.claimsaathi.extraction.ModelAnswers.DecisionRow;
import com.claimsaathi.extraction.ModelAnswers.PolicyAnswer;
import com.claimsaathi.extraction.PolicySentences.Sentence;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClaimAssemblerTest {
    private static final SourceText BILL = new SourceText(List.of(
            "2026-11-02 Private room 4 32,000.00\n2026-11-02 Blood test 1 500.00\n2026-11-02 Blood test 1 500.00\nTotal 33000.00"));
    private static final SourceText LETTER = new SourceText(List.of(
            "Private room 32000 12000 limit 4.1\nBlood test 500 100 4.2\nBlood test 500 50 4.2\nTotal 12150"));
    private static final List<Sentence> POLICY = List.of(
            new Sentence(2, "4.1", "Room rent is covered up to Rs. 5,000 per day."),
            new Sentence(2, "4.2", "Doctor charges are reduced in the same proportion."),
            new Sentence(2, "4.2", "This does not apply to pharmacy or implants."));
    private final ClaimAssembler claim = new ClaimAssembler();

    private static BigDecimal n(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static BillRow row(String description, ItemCategory category, String quantity, String amount) {
        return new BillRow("2026-11-02", description, category, n(quantity), n(amount));
    }

    private static DecisionRow cut(String description, String billed, String cut, String clause) {
        return new DecisionRow(description, n(billed), n(cut), DeductionReason.PROPORTIONATE, clause);
    }

    private void goodBill() {
        claim.bill(List.of(new BillPage(List.of(row("Private room", ItemCategory.ROOM, "4", "32000"),
                row("Blood test", ItemCategory.DIAGNOSTICS, "1", "500"), row("Blood test", ItemCategory.DIAGNOSTICS, "1", "500")),
                n("33000"))), BILL);
    }

    private List<String> messages(Extraction result) {
        return result.notes().stream().map(ReviewNote::message).toList();
    }

    @Test
    void cleanAnswersNeedNoReview() {
        goodBill();
        claim.decision(List.of(new DecisionPage(List.of(cut("Private room", "32000", "12000", "4.1"),
                cut("Blood test", "500", "100", "4.2"), cut("Blood test", "500", "50", "4.2")), n("12150"))), LETTER);
        claim.policy(new PolicyAnswer(1, n("5000"), 2, 3), POLICY, new SourceText(List.of()));
        var result = claim.build();
        assertThat(result.notes()).isEmpty();
        assertThat(result.claim().deductions()).extracting(d -> d.billItemId()).containsExactly("item-1", "item-2", "item-3");
        assertThat(result.claim().policy().roomRentClause().quote()).isEqualTo(POLICY.getFirst().text());
        assertThat(result.claim().policy().protectedCategories())
                .containsExactlyInAnyOrder(ItemCategory.PHARMACY, ItemCategory.IMPLANT);
    }

    @Test
    void inventedAmountsAreDroppedAndTheGapIsReported() {
        claim.bill(List.of(new BillPage(List.of(row("Private room", ItemCategory.ROOM, "4", "32000"),
                row("Helicopter", ItemCategory.OTHER, "1", "99999")), n("33000"))), BILL);
        var result = claim.build();
        assertThat(result.claim().items()).hasSize(1);
        assertThat(messages(result)).anyMatch(m -> m.contains("\"Helicopter\" was left out"))
                .anyMatch(m -> m.contains("add up to 32000.00 but the bill says 33000.00"));
    }

    @Test
    void unclearRowsAreKeptWithANote() {
        claim.bill(List.of(new BillPage(List.of(new BillRow("yesterday", "Private room", ItemCategory.ROOM, n("0"), n("32000")),
                new BillRow(null, "Blood test", null, null, n("500"))), n("0"))), BILL);
        var result = claim.build();
        assertThat(result.claim().items()).hasSize(2).allMatch(i -> i.serviceDate() == null && i.quantity() == null);
        assertThat(messages(result)).anyMatch(m -> m.contains("number of days")).anyMatch(m -> m.contains("Choose a category"))
                .anyMatch(m -> m.contains("bill total was not found"));
    }

    @Test
    void chargeNamesFillInForACategoryTheModelMissed() {
        var source = new SourceText(List.of("Nursing charges 100 Nursing and pharmacy 200 Sundries 300"));
        claim.bill(List.of(new BillPage(List.of(row("Nursing charges", ItemCategory.OTHER, null, "100"),
                row("Nursing and pharmacy", null, null, "200"), row("Sundries", ItemCategory.OTHER, null, "300")), null)), source);
        assertThat(claim.build().claim().items()).extracting(i -> i.category())
                .containsExactly(ItemCategory.NURSING, ItemCategory.OTHER, ItemCategory.OTHER);
    }

    @Test
    void badDeductionsNeverAttachToTheWrongCharge() {
        goodBill();
        claim.decision(List.of(new DecisionPage(List.of(cut("Room", "32000", "12000", "9.9"), cut("Surprise", "123", "100", ""),
                cut("Blood test", "500", "12000", "4.2"), cut("Blood test", "500", "0", null), cut("Fake", "1", "77", null)),
                n("12150"))), LETTER);
        var cuts = claim.build().claim().deductions();
        assertThat(cuts).extracting(d -> d.billItemId()).containsExactly("item-1", null, null);
        assertThat(cuts.getFirst().citedClause()).isNull();
        assertThat(messages(claim.build())).anyMatch(m -> m.contains("Choose which charge \"Surprise\""))
                .anyMatch(m -> m.contains("larger than the charge")).anyMatch(m -> m.contains("\"Fake\" was left out"))
                .anyMatch(m -> m.contains("the letter says 12150.00"));
    }

    @Test
    void impossibleDeductionsAreRemovedButTheBillIsKept() {
        claim.bill(List.of(new BillPage(List.of(row("Blood test", ItemCategory.DIAGNOSTICS, "1", "500")), n("500"))), BILL);
        claim.decision(List.of(new DecisionPage(List.of(cut("Other", "1", "12000", null)), n("12000"))), LETTER);
        var result = claim.build();
        assertThat(result.claim().items()).hasSize(1);
        assertThat(result.claim().deductions()).isEmpty();
        assertThat(messages(result)).anyMatch(m -> m.contains("do not fit the bill"));
    }

    @Test
    void policyAnswersMustPointAtSentencesThatSaySo() {
        goodBill();
        // wrong limit, sentences swapped, and one that does not exist
        for (var answer : List.of(new PolicyAnswer(1, n("6000"), 3, 2), new PolicyAnswer(99, n("5000"), -1, 50),
                new PolicyAnswer(0, null, 0, 0))) {
            claim.policy(answer, POLICY, new SourceText(List.of()));
            var policy = claim.build().claim().policy();
            assertThat(policy.roomRentCapPerDay()).isNull();
            assertThat(policy.roomRentClause()).isNull();
            assertThat(policy.reducibleCategories()).isEmpty();
            assertThat(policy.protectedCategories()).isEmpty();
            assertThat(policy.proportionateClause()).isNull();
        }
    }

    @Test
    void emptyOrNullAnswersLeaveTheFormBlank() {
        claim.bill(Arrays.asList(new BillPage(null, null), new BillPage(Arrays.asList((BillRow) null), null)), BILL);
        claim.decision(List.of(new DecisionPage(null, null)), LETTER);
        assertThat(claim.build().claim()).isNull();
        assertThat(messages(claim.build())).anyMatch(m -> m.contains("Enter the claim details by hand"));
    }
}
