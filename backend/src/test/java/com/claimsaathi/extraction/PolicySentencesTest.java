package com.claimsaathi.extraction;

import com.claimsaathi.audit.ItemCategory;
import com.claimsaathi.extraction.PolicySentences.Sentence;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PolicySentencesTest {
    @Test
    void joinsWrappedLinesAndTracksPageAndClause() {
        var sentences = PolicySentences.split(List.of("1. Definitions\n1.1 Room rent means the\ndaily charge.",
                "4.2 If the room costs more,\ndoctor fees are reduced. This does not apply to implants.\nRoom rent is up to Rs. 5,000 per day."));
        assertThat(sentences).containsExactly(
                new Sentence(1, "1", "Definitions"),
                new Sentence(1, "1.1", "Room rent means the daily charge."),
                new Sentence(2, "4.2", "If the room costs more, doctor fees are reduced."),
                new Sentence(2, "4.2", "This does not apply to implants."),
                new Sentence(2, "4.2", "Room rent is up to Rs. 5,000 per day."));
    }

    @Test
    void keepsLongPoliciesSmallEnoughForTheModel() {
        String page = "2.1 We cover ambulances.\n" + "3.1 Room rent is limited.\n".repeat(200);
        assertThat(PolicySentences.relevant(PolicySentences.split(Collections.nCopies(5, page))))
                .hasSize(80).noneMatch(s -> s.text().contains("ambulance"));
    }

    @Test
    void findsChargesByWholeWord() {
        assertThat(ChargeWords.in("Surgeon, nursing and operation theatre charges in the same proportion"))
                .containsExactlyInAnyOrder(ItemCategory.DOCTOR, ItemCategory.NURSING, ItemCategory.OPERATION_THEATRE);
        assertThat(ChargeWords.in("Medicines, consumables, diagnostic tests, stents and ICU"))
                .containsExactlyInAnyOrder(ItemCategory.PHARMACY, ItemCategory.CONSUMABLES, ItemCategory.DIAGNOSTICS,
                        ItemCategory.IMPLANT, ItemCategory.ICU);
        assertThat(ChargeWords.in("Particular difficulties")).isEmpty();
    }
}
