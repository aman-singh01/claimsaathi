package com.claimsaathi.policy;

import com.claimsaathi.IntegrationTest;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the real model on two synthetic policies with hand-written questions. Settings were chosen on
 * the first only; the second shows how they hold up on other wording and layout.
 */
class SearchQualityTest extends IntegrationTest {
    record Question(String text, List<String> answers) {
    }

    @Autowired PolicyIndex index;

    private UUID policyCase(List<String> pages) throws Exception {
        String url = uploadedCase(signUp());
        UUID caseId = UUID.fromString(url.substring(url.lastIndexOf('/') + 1));
        index.replace(jdbc.sql("SELECT id FROM documents WHERE case_id = ? AND type = 'POLICY'").param(caseId).query(UUID.class).single(),
                index.prepare(pages));
        return caseId;
    }

    private static String resource(String name) throws Exception {
        try (var in = SearchQualityTest.class.getResourceAsStream("/search/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        }
    }

    private static List<Question> questions(String name) throws Exception {
        return resource(name).lines().filter(l -> !l.startsWith("#")).map(l -> l.split(" \\| "))
                .map(p -> new Question(p[0], p[1].equals("none") ? List.of() : List.of(p[1].split(", ")))).toList();
    }

    private static List<String> samplePolicy() throws Exception {
        List<String> pages = new ArrayList<>();
        try (var document = Loader.loadPDF(demoPdf("insurance-policy.pdf"))) {
            var stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                pages.add(stripper.getText(document).strip());
            }
        }
        return pages;
    }

    /** Counts of questions. weak is how many got no clear match, which is right only when nothing answers them. */
    private record Quality(int answerable, int first, int inTopThree, int weak, int unanswerable, int weakUnanswerable) {
    }

    private Quality measure(String name, List<String> pages, List<Question> questions) throws Exception {
        UUID caseId = policyCase(pages);
        int answerable = 0, first = 0, topThree = 0, weak = 0, unanswerable = 0, weakUnanswerable = 0;
        for (Question q : questions) {
            List<PolicyIndex.Match> found = index.search(caseId, q.text(), 3);
            boolean clear = found.getFirst().clear();
            if (q.answers().isEmpty()) {
                unanswerable++;
                weakUnanswerable += clear ? 0 : 1;
                continue;
            }
            List<String> sections = found.stream().map(PolicyIndex.Match::section).toList();
            answerable++;
            first += q.answers().contains(sections.getFirst()) ? 1 : 0;
            topThree += sections.stream().anyMatch(q.answers()::contains) ? 1 : 0;
            weak += clear ? 0 : 1;
            if (!q.answers().contains(sections.getFirst())) {
                System.out.println("QUALITY   " + q.text() + " wanted " + q.answers() + " got " + sections);
            }
        }
        Quality quality = new Quality(answerable, first, topThree, weak, unanswerable, weakUnanswerable);
        System.out.println("QUALITY " + name + ": " + quality);
        return quality;
    }

    /** The limits sit a little below the measured results, so that a change that makes search worse fails. */
    @Test
    void findsTheRightClause() throws Exception {
        Quality sample = measure("sample policy", samplePolicy(), questions("sample-questions.txt"));
        Quality other = measure("unseen policy", List.of(resource("other-policy.txt").split("\f")), questions("other-questions.txt"));
        assertThat(sample.first()).isGreaterThanOrEqualTo(29);
        assertThat(sample.inTopThree()).isGreaterThanOrEqualTo(33);
        assertThat(other.first()).isGreaterThanOrEqualTo(27);
        assertThat(other.inTopThree()).isGreaterThanOrEqualTo(31);
        assertThat(other.weakUnanswerable()).isGreaterThanOrEqualTo(6);
    }
}
