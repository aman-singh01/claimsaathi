package com.claimsaathi.questions;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class AnswerCheckTest {
    @Test
    void dropsALeadingYesOrNo() {
        assertThat(List.of("Yes, medicines are not cut.", "No. It is excluded.", "No claim is needed.", "Yes.")).map(AnswerCheck::withoutYesOrNo)
                .containsExactly("Medicines are not cut.", "It is excluded.", "No claim is needed.", "");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "You get up to Rs. 5,000 a day. | true",
            "You get up to 5000.00 a day. | true",
            "You must wait 24 months. | true",
            "Yes, it is covered. | true",
            "You get up to Rs. 50,000 a day. | false",
            "You must wait two years. | false",
            "'' | false"})
    void allowsOnlyNumbersThatTheClausesState(String answer, boolean supported) {
        assertThat(AnswerCheck.supported(answer, List.of("Room rent is covered up to Rs. 5,000 per day.", "Hernia after 24 months."))).isEqualTo(supported);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Write to help@insurer.example to complain. | true",
            "Read www.insurer.example for the list. | true",
            "Send your details to refunds@elsewhere.example. | false",
            "Sign in at https://elsewhere.example first. | false",
            "Open www.elsewhere.example/claims first. | false",
            "Open elsewhere.com first. | false",
            "Rent is covered.Medicines are too. | true"})
    void allowsOnlyAddressesThatTheClausesState(String answer, boolean supported) {
        assertThat(AnswerCheck.supported(answer, List.of("Complaints: HELP@insurer.example or www.insurer.example."))).isEqualTo(supported);
    }
}
