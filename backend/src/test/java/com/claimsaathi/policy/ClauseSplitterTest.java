package com.claimsaathi.policy;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClauseSplitterTest {
    @Test
    void keepsAClauseWholeUnderItsHeadings() {
        assertThat(ClauseSplitter.split(List.of("""
                4. Limits
                4.2 Reduced charges
                If the room costs more, doctor fees are reduced.
                Drugs are not reduced within
                30 days of admission.
                4.3 Cataract is limited to
                2.5 times the base amount.""")))
                .containsExactly(
                        new Clause(1, "4.2", "Limits, Reduced charges", "If the room costs more, doctor fees are reduced. Drugs are not reduced within 30 days of admission."),
                        new Clause(1, "4.3", "Limits", "Cataract is limited to 2.5 times the base amount."));
    }

    @Test
    void doesNotTakeAWrappedSentenceForAHeading() {
        assertThat(ClauseSplitter.split(List.of("8. Complaints\n8.2 If you are not satisfied, you can take the complaint to the Insurance\nOmbudsman.")))
                .containsExactly(new Clause(1, "8.2", "Complaints", "If you are not satisfied, you can take the complaint to the Insurance Ombudsman."));
    }

    @Test
    void dropsPageHeadersAndFootersAndCitesThePageWhereTextStands() {
        assertThat(ClauseSplitter.split(List.of(
                "Insurer Ltd.\n1.1 We pay for one.\nMore of one.\nEven more.\nPage 1 of 2",
                "Insurer Ltd.\nThe rest of one.\n1.2 We pay for two.\nPage 2 of 2")))
                .containsExactly(new Clause(1, "1.1", "", "We pay for one. More of one. Even more."),
                        new Clause(2, "1.1", "", "The rest of one."), new Clause(2, "1.2", "", "We pay for two."));
    }

    @Test
    void cutsLongTextWithoutLosingAnyAndCopesWithoutNumbers() {
        String text = "We cover many things in this very long clause. ".repeat(60).strip();
        var clauses = ClauseSplitter.split(List.of(text, "", "x".repeat(1500)));
        assertThat(clauses).allMatch(c -> c.text().length() <= 700 && c.section() == null);
        assertThat(String.join(" ", clauses.stream().filter(c -> c.page() == 1).map(Clause::text).toList())).isEqualTo(text);
        assertThat(clauses.stream().filter(c -> c.page() == 3).mapToInt(c -> c.text().length()).sum()).isEqualTo(1500);
        assertThat(ClauseSplitter.split(List.of("", ""))).isEmpty();
    }
}
