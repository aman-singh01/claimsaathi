package com.claimsaathi.extraction;

import com.claimsaathi.audit.AuditContext;
import com.claimsaathi.audit.BillItem;
import com.claimsaathi.audit.Deduction;
import com.claimsaathi.audit.DeductionReason;
import com.claimsaathi.audit.ItemCategory;
import com.claimsaathi.audit.PolicyClause;
import com.claimsaathi.audit.PolicyTerms;
import com.claimsaathi.extraction.PolicySentences.Sentence;
import com.claimsaathi.shared.InvalidClaimException;
import com.claimsaathi.shared.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Turns the model's answers into a claim. Nothing is taken on trust: a value that is not in the
 * document, does not add up or cannot be placed becomes a note for the user.
 */
final class ClaimAssembler {
    private final List<ReviewNote> notes = new ArrayList<>();
    private final List<BillItem> items = new ArrayList<>();
    private final List<Deduction> deductions = new ArrayList<>();
    private BigDecimal billTotal;
    private PolicyTerms policy = new PolicyTerms(null, null, Set.of(), Set.of(), null);

    void note(String field, String message) {
        notes.add(new ReviewNote(field, message));
    }

    void bill(List<ModelAnswers.BillPage> pages, SourceText source) {
        for (ModelAnswers.BillPage page : pages) {
            for (ModelAnswers.BillRow row : page.items() == null ? List.<ModelAnswers.BillRow>of() : page.items()) {
                addItem(row, source);
            }
            if (usable(page.total(), source)) {
                billTotal = Money.require(page.total(), "total");
            }
        }
        BigDecimal added = Money.sum(items.stream().map(BillItem::amount).toList());
        if (billTotal == null) {
            note("statedBillTotal", "The bill total was not found. Enter it if the bill shows one.");
        } else if (billTotal.compareTo(added) != 0) {
            note("items", "The charges read add up to %s but the bill says %s. Check for a missing or misread row."
                    .formatted(added, billTotal));
        }
    }

    private void addItem(ModelAnswers.BillRow row, SourceText source) {
        String id = "item-" + (items.size() + 1);
        if (row == null || row.description() == null || row.description().isBlank()) {
            note("items", "A charge without a description was left out");
            return;
        }
        String description = shorten(row.description());
        if (!usable(row.amount(), source)) {
            note("items", "\"%s\" was left out because its amount was not found in the bill".formatted(description));
            return;
        }
        if (source.unsure(row.amount())) {
            note("items/" + id, "The amount of \"%s\" was hard to read in the scan. Check it.".formatted(description));
        }
        if (!source.has(description)) {
            note("items/" + id, "Check the description of this charge");
        }
        ItemCategory category = category(row, description);
        if (category == ItemCategory.OTHER) {
            note("items/" + id, "Choose a category for \"%s\"".formatted(description));
        }
        LocalDate date = date(row.date());
        if (date == null) {
            note("items/" + id, "The date of \"%s\" was not found".formatted(description));
        }
        BigDecimal quantity = usable(row.quantity(), source) && valid(() -> Money.requireDecimal(row.quantity(), "quantity", 3))
                ? row.quantity() : null;
        if (quantity == null && category == ItemCategory.ROOM) {
            note("items/" + id, "Enter the number of days for \"%s\"".formatted(description));
        }
        items.add(new BillItem(id, category, description, date,
                quantity, row.amount()));
    }

    /** The model often says OTHER for charges whose name makes the type plain. */
    private static ItemCategory category(ModelAnswers.BillRow row, String description) {
        if (row.category() != null && row.category() != ItemCategory.OTHER) {
            return row.category();
        }
        Set<ItemCategory> named = ChargeWords.in(description);
        return named.size() == 1 ? named.iterator().next() : ItemCategory.OTHER;
    }

    /** Call after bill, because deductions are matched to its charges. */
    void decision(List<ModelAnswers.DecisionPage> pages, SourceText source) {
        List<BillItem> unmatched = new ArrayList<>(items);
        BigDecimal statedCut = null;
        for (ModelAnswers.DecisionPage page : pages) {
            for (ModelAnswers.DecisionRow row : page.rows() == null ? List.<ModelAnswers.DecisionRow>of() : page.rows()) {
                addDeduction(row, source, unmatched);
            }
            if (usable(page.totalCut(), source)) {
                statedCut = Money.require(page.totalCut(), "total");
            }
        }
        BigDecimal added = Money.sum(deductions.stream().map(Deduction::amount).toList());
        if (statedCut == null) {
            note("deductions", "The total deduction was not found. Compare the list with the letter.");
        } else if (statedCut.compareTo(added) != 0) {
            note("deductions", "The deductions read add up to %s but the letter says %s. Check for a missing or misread row."
                    .formatted(added, statedCut));
        }
    }

    private void addDeduction(ModelAnswers.DecisionRow row, SourceText source, List<BillItem> unmatched) {
        if (row == null || row.description() == null || row.cut() == null) {
            note("deductions", "A deduction that could not be read was left out");
            return;
        }
        String description = shorten(row.description());
        BillItem item = match(row, unmatched);
        if (row.cut().signum() == 0) {
            return;
        }
        if (!usable(row.cut(), source)) {
            note("deductions", "The deduction for \"%s\" was left out because its amount was not found in the letter".formatted(description));
            return;
        }
        String id = "cut-" + (deductions.size() + 1);
        if (item == null) {
            note("deductions/" + id, "Choose which charge \"%s\" belongs to".formatted(description));
        } else if (row.cut().compareTo(item.amount()) > 0) {
            note("deductions/" + id, "This deduction is larger than the charge \"%s\". Check both amounts.".formatted(description));
            item = null;
        }
        if (source.unsure(row.cut())) {
            note("deductions/" + id, "The deduction for \"%s\" was hard to read in the scan. Check it.".formatted(description));
        }
        String clause = row.clause() == null || row.clause().isBlank() ? null : row.clause().strip();
        if (clause != null && !source.has(clause)) {
            note("deductions/" + id, "The clause given for \"%s\" was not found in the letter".formatted(description));
            clause = null;
        }
        deductions.add(new Deduction(id, item == null ? null : item.id(), row.cut(),
                row.reason() == null ? DeductionReason.NOT_STATED : row.reason(), description, clause));
    }

    /** Same name and amount first, then an amount only one charge has. Each charge is used once. */
    private static BillItem match(ModelAnswers.DecisionRow row, List<BillItem> unmatched) {
        if (row.billed() == null) {
            return null;
        }
        Predicate<BillItem> sameAmount = i -> i.amount().compareTo(row.billed()) == 0;
        String name = SourceText.normalise(row.description());
        BillItem found = unmatched.stream().filter(sameAmount)
                .filter(i -> SourceText.normalise(i.description()).equals(name)).findFirst().orElse(null);
        if (found == null) {
            List<BillItem> candidates = unmatched.stream().filter(sameAmount).toList();
            found = candidates.size() == 1 ? candidates.getFirst() : null;
        }
        unmatched.remove(found);
        return found;
    }

    void policy(ModelAnswers.PolicyAnswer answer, List<Sentence> sentences, SourceText source) {
        Sentence room = at(sentences, answer.roomLimitSentence());
        BigDecimal cap = answer.roomLimitPerDay();
        boolean roomFound = room != null && PolicySentences.mentions(room.text(), "room")
                && usable(cap, new SourceText(List.of(room.text())));
        if (!roomFound) {
            note("policy/roomRentCapPerDay", "A daily room rent limit in rupees was not found. Check the policy.");
        }

        if (roomFound && source.unsure(cap)) {
            note("policy/roomRentCapPerDay", "The room rent limit was hard to read in the scan. Check it.");
        }

        Sentence reduced = at(sentences, answer.reducedSentence());
        Sentence exempt = at(sentences, answer.exemptSentence());
        if (reduced != null && !PolicySentences.mentions(reduced.text(), "proportion", "reduc", "same ratio")) {
            reduced = null;
        }
        if (exempt != null && !PolicySentences.mentions(exempt.text(), " not ", "except", "exclud", "exempt")) {
            exempt = null;
        }
        Set<ItemCategory> reducible = reduced == null ? Set.of() : ChargeWords.in(reduced.text());
        Set<ItemCategory> isProtected = exempt == null ? Set.of() : ChargeWords.in(exempt.text());
        if (reducible.stream().anyMatch(isProtected::contains)) {
            note("policy/reducibleCategories", "The policy's lists of reduced and protected charges overlap. Fill them in from the policy.");
            reducible = Set.of();
            isProtected = Set.of();
        } else if (reducible.isEmpty() || isProtected.isEmpty()) {
            note("policy/reducibleCategories", "Check which charges the policy reduces, and which it protects, when the room costs too much.");
        }
        Sentence basis = !isProtected.isEmpty() ? exempt : reducible.isEmpty() ? null : reduced;
        policy = new PolicyTerms(roomFound ? cap : null, roomFound ? clause(room) : null, reducible, isProtected, clause(basis));
    }

    Extraction build() {
        if (items.isEmpty()) {
            note("items", "No charges could be read. Enter the claim details by hand.");
            return new Extraction(null, List.copyOf(notes));
        }
        try {
            return new Extraction(new AuditContext(billTotal, items, deductions, policy), List.copyOf(notes));
        } catch (InvalidClaimException e) {
            note("deductions", "The deductions do not fit the bill (%s). Enter them by hand.".formatted(e.getMessage()));
            return new Extraction(new AuditContext(billTotal, items, List.of(), policy), List.copyOf(notes));
        }
    }

    private static PolicyClause clause(Sentence s) {
        return s == null ? null : new PolicyClause(s.section() == null ? "unnumbered" : s.section(), s.page(), s.text());
    }

    private static Sentence at(List<Sentence> sentences, int number) {
        return number >= 1 && number <= sentences.size() ? sentences.get(number - 1) : null;
    }

    /** More than zero, a sensible size, and printed in the document. */
    private static boolean usable(BigDecimal value, SourceText source) {
        return value != null && value.signum() > 0 && valid(() -> Money.require(value, "amount")) && source.has(value);
    }

    private static boolean valid(Runnable check) {
        try {
            check.run();
            return true;
        } catch (InvalidClaimException e) {
            return false;
        }
    }

    private static LocalDate date(String text) {
        try {
            return text == null ? null : LocalDate.parse(text.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String shorten(String text) {
        String clean = text.strip().replaceAll("\\s+", " ");
        return clean.substring(0, Math.min(clean.length(), 200));
    }
}
