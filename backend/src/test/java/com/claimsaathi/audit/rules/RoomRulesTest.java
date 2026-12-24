package com.claimsaathi.audit.rules;

import com.claimsaathi.audit.Finding;
import com.claimsaathi.audit.Finding.Status;
import com.claimsaathi.audit.PolicyTerms;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Set;

import static com.claimsaathi.audit.Claims.*;
import static com.claimsaathi.audit.DeductionReason.*;
import static com.claimsaathi.audit.ItemCategory.*;
import static org.assertj.core.api.Assertions.assertThat;

class RoomRulesTest {
    private final RoomRentLimitRule roomRule = new RoomRentLimitRule();
    private final WrongProportionateCutRule ratioRule = new WrongProportionateCutRule();

    @ParameterizedTest
    @CsvSource({"12000, LOOKS_CORRECT, 0", "11000, LOOKS_CORRECT, 0", "12000.01, LIKELY_ISSUE, 0.01"})
    void allowsRoomRentCutUpToTheExcess(String deducted, Status status, String amount) {
        var finding = roomRule.evaluate(claim(policy("5000"), List.of(room("r", 4, "32000")),
                cut("1", "r", ROOM_RENT_LIMIT, deducted))).getFirst();
        assertThat(finding.status()).isEqualTo(status);
        assertThat(finding.amount()).isEqualByComparingTo(amount);
    }

    @Test
    void roomUnderTheCapAllowsNoCut() {
        var finding = roomRule.evaluate(claim(policy("5000"), List.of(room("r", 2, "10000")),
                cut("1", "r", ROOM_RENT_LIMIT, "500"))).getFirst();
        assertThat(finding.amount()).isEqualByComparingTo("500");
    }

    @Test
    void unknownCapNeedsInfoAndNoCutMeansNoFinding() {
        var room = List.of(room("r", 4, "32000"));
        assertThat(roomRule.evaluate(claim(policy(null), room, cut("1", "r", ROOM_RENT_LIMIT, "1"))).getFirst().status())
                .isEqualTo(Status.NEEDS_INFO);
        assertThat(roomRule.evaluate(claim(policy("5000"), room))).isEmpty();
        assertThat(ratioRule.evaluate(claim(policy("5000"), room))).isEmpty();
    }

    @Test
    void protectedChargeMustNotBeCutEvenWhenTheRoomCapIsUnknown() {
        var finding = ratioRule.evaluate(claim(policy(null), List.of(item("med", PHARMACY, "1000")),
                cut("1", "med", PROPORTIONATE, "375"))).getFirst();
        assertThat(finding.status()).isEqualTo(Status.LIKELY_ISSUE);
        assertThat(finding.amount()).isEqualByComparingTo("375");
    }

    @ParameterizedTest
    @CsvSource({"375, LOOKS_CORRECT, 0", "376, LOOKS_CORRECT, 0", "376.01, LIKELY_ISSUE, 1.01"})
    void reducibleChargeMayBeCutByTheRoomRatio(String deducted, Status status, String amount) {
        var finding = ratioRule.evaluate(claim(policy("5000"),
                List.of(room("r", 4, "32000"), item("doc", DOCTOR, "1000")),
                cut("1", "doc", PROPORTIONATE, deducted))).getFirst();
        assertThat(finding.status()).isEqualTo(status);
        assertThat(finding.amount()).isEqualByComparingTo(amount);
    }

    @Test
    void splitCutsOnOneChargeAreJudgedTogether() {
        var finding = ratioRule.evaluate(claim(policy("5000"),
                List.of(room("r", 4, "32000"), item("doc", DOCTOR, "1000")),
                cut("1", "doc", PROPORTIONATE, "300"), cut("2", "doc", PROPORTIONATE, "300"))).getFirst();
        assertThat(finding.amount()).isEqualByComparingTo("225");
    }

    @Test
    void uncoveredCategoryMixedRatesAndUnlinkedCutsNeedInfo() {
        var icu = claim(policy("5000"), List.of(room("r", 4, "32000"), item("icu", ICU, "1000")),
                cut("1", "icu", PROPORTIONATE, "375"));
        var mixedRates = claim(policy("5000"), List.of(room("r1", 1, "8000"), room("r2", 1, "4000"),
                item("doc", DOCTOR, "1000")), cut("1", "doc", PROPORTIONATE, "375"));
        var unlinked = claim(policy("5000"), List.of(room("r", 4, "32000")), cut("1", null, PROPORTIONATE, "375"));
        var noClause = claim(new PolicyTerms(rs("5000"), ROOM_CLAUSE, Set.of(), Set.of(PHARMACY), null),
                List.of(item("med", PHARMACY, "1000")), cut("1", "med", PROPORTIONATE, "375"));
        for (var context : List.of(icu, mixedRates, unlinked, noClause)) {
            assertThat(ratioRule.evaluate(context)).extracting(Finding::status).containsExactly(Status.NEEDS_INFO);
        }
    }

    private static final com.claimsaathi.audit.PolicyClause ROOM_CLAUSE = com.claimsaathi.audit.Claims.ROOM;
}
