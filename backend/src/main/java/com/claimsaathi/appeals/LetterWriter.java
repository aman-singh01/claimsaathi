package com.claimsaathi.appeals;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.AuditReport;
import com.claimsaathi.audit.BillItem;
import com.claimsaathi.audit.Deduction;
import com.claimsaathi.audit.DeductionReason;
import com.claimsaathi.audit.Finding;
import com.claimsaathi.audit.PolicyClause;
import com.claimsaathi.audit.RoomRent;
import com.claimsaathi.shared.Money;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Drafts the letter to the insurer from the audit results. Fixed wording and no language model: a
 * wrong figure or an invented clause in a signed letter would harm the person sending it.
 */
final class LetterWriter {
    static final List<String> BLANKS = List.of("Insurer's name", "Policy number", "Claim number", "Patient's name",
            "Your name", "Your phone number and address");
    private static final int MAX_LISTED = 30;

    private final AuditContext claim;
    private final AuditReport report;
    private final List<String> paragraphs = new ArrayList<>();
    private int points;

    private LetterWriter(AuditContext claim, AuditReport report) {
        this.claim = claim;
        this.report = report;
    }

    /** The letter without its date, or empty when there is nothing to ask the insurer. */
    static Optional<String> write(AuditContext claim, AuditReport report) {
        List<Finding> open = report.findings().stream()
                .filter(f -> f.raiseWith() == Finding.Party.INSURER && f.status() != Finding.Status.LOOKS_CORRECT).toList();
        return open.isEmpty() ? Optional.empty() : Optional.of(new LetterWriter(claim, report).write(open));
    }

    private String write(List<Finding> open) {
        boolean disputes = Money.isPositive(report.disputed());
        String disputed = Money.rupees(report.disputed());
        paragraphs.add("To\nThe Grievance Officer\n[Insurer's name]");
        paragraphs.add(disputes
                ? "Subject: Request to review claim deductions of " + disputed
                : "Subject: Request to explain claim deductions");
        paragraphs.add("Policy number: [Policy number]\nClaim number: [Claim number]\nPatient: [Patient's name]");
        paragraphs.add("Dear Sir or Madam,");
        paragraphs.add("The hospital bill for this claim was %s. You deducted %s and paid %s. %s".formatted(
                Money.rupees(report.billed()), Money.rupees(report.deducted()), Money.rupees(report.paid()),
                disputes ? "Please review %s of these deductions, for the reasons below.".formatted(disputed)
                        : "Please explain the deductions below."));
        open.stream().filter(f -> f.status() == Finding.Status.LIKELY_ISSUE).forEach(this::dispute);
        open.stream().filter(f -> f.status() == Finding.Status.NEEDS_INFO).forEach(this::question);
        paragraphs.add(disputes
                ? "Please pay the %s. If you decide not to pay any part of it, please send me your reasons in writing, with your calculation and the policy clause you rely on.".formatted(disputed)
                : "Please send me your answer in writing, with your calculation and the policy clause you rely on.");
        paragraphs.add("I am enclosing copies of the hospital bill, the policy and your decision letter.");
        paragraphs.add("Yours faithfully,");
        paragraphs.add("[Your name]\n[Your phone number and address]");
        return String.join("\n\n", paragraphs) + "\n";
    }

    private void dispute(Finding finding) {
        String amount = Money.rupees(finding.amount());
        switch (finding.ruleCode()) {
            case "ROOM_RENT_LIMIT" -> {
                BigDecimal deducted = total(claim.deductionsFor(DeductionReason.ROOM_RENT_LIMIT));
                point("Room rent", amount);
                paragraphs.add("You deducted %s for room rent. By the policy limit, at most %s could be deducted."
                        .formatted(Money.rupees(deducted), Money.rupees(deducted.subtract(finding.amount()))));
                quote(finding.clause());
            }
            case "WRONG_PROPORTIONATE_CUT" -> {
                List<Deduction> cuts = proportionate(d -> finding.billItemIds().contains(d.billItemId()));
                // The rule reports protected charges and over-reduced ones as separate findings
                if (cuts.stream().map(claim::itemFor).flatMap(Optional::stream)
                        .allMatch(item -> claim.policy().protectedCategories().contains(item.category()))) {
                    point("Charges the policy protects", amount);
                    paragraphs.add("You reduced these charges because of the room rent:\n" + list(cuts));
                    quote(finding.clause());
                    paragraphs.add("As I read this clause, these charges should not have been reduced.");
                } else {
                    point("Charges reduced by too much", amount);
                    paragraphs.add("You reduced these charges because of the room rent:\n" + list(cuts));
                    String share = RoomRent.from(claim).map(r -> "The policy covers %s of the room rent. ".formatted(r.percentEligible())).orElse("");
                    paragraphs.add(share + "Reducing these charges in the same proportion gives %s less than you deducted.".formatted(amount));
                    quote(finding.clause());
                }
            }
            case "UNEXPLAINED_DEDUCTION" -> {
                point("Deductions without a reason", amount);
                paragraphs.add("Your letter gives no reason for these deductions:\n" + list(claim.deductionsFor(DeductionReason.NOT_STATED).stream()
                        .filter(d -> Money.isPositive(d.amount())).toList()));
            }
            default -> {
                point(finding.title(), amount);
                quote(finding.clause());
            }
        }
    }

    private void question(Finding finding) {
        switch (finding.ruleCode()) {
            case "ROOM_RENT_LIMIT" -> {
                point("Room rent", null);
                paragraphs.add("You deducted %s for room rent. Please send me the daily limit, the number of days and the policy clause you used."
                        .formatted(Money.rupees(total(claim.deductionsFor(DeductionReason.ROOM_RENT_LIMIT)))));
            }
            case "WRONG_PROPORTIONATE_CUT" -> {
                point("Charges reduced because of the room rent", null);
                paragraphs.add("Please explain how you worked out these deductions, and which policy clause allows them:\n"
                        + list(proportionate(d -> d.billItemId() == null || finding.billItemIds().contains(d.billItemId()))));
            }
            case "UNEXPLAINED_DEDUCTION" -> {
                point("Deductions without a policy clause", null);
                paragraphs.add("Your letter gives a reason for these deductions but no policy clause. Please tell me which clause applies to each:\n"
                        + list(claim.deductions().stream().filter(d -> Money.isPositive(d.amount())
                        && d.reason() != DeductionReason.NOT_STATED && !d.hasCitedClause()).toList()));
            }
            default -> point(finding.title(), null);
        }
    }

    private void point(String title, String amount) {
        paragraphs.add("%d. %s%s".formatted(++points, title, amount == null ? "" : ": " + amount));
    }

    private void quote(PolicyClause clause) {
        if (clause != null) {
            paragraphs.add("Policy clause %s (page %d) says: \"%s\"".formatted(oneLine(clause.section()), clause.page(), oneLine(clause.quote())));
        }
    }

    private List<Deduction> proportionate(Predicate<Deduction> wanted) {
        return claim.deductionsFor(DeductionReason.PROPORTIONATE).stream()
                .filter(d -> Money.isPositive(d.amount())).filter(wanted).toList();
    }

    private String list(List<Deduction> deductions) {
        List<String> lines = new ArrayList<>(deductions.stream().limit(MAX_LISTED)
                .map(d -> "- %s: %s deducted".formatted(name(d), Money.rupees(d.amount()))).toList());
        if (deductions.size() > MAX_LISTED) {
            List<Deduction> rest = deductions.subList(MAX_LISTED, deductions.size());
            lines.add("- %d more charges: %s deducted".formatted(rest.size(), Money.rupees(total(rest))));
        }
        return String.join("\n", lines);
    }

    private String name(Deduction deduction) {
        return claim.itemFor(deduction).map(BillItem::description).map(LetterWriter::oneLine)
                .orElse("A deduction not linked to a charge");
    }

    private static String oneLine(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }

    private static BigDecimal total(List<Deduction> deductions) {
        return Money.sum(deductions.stream().map(Deduction::amount).toList());
    }
}
