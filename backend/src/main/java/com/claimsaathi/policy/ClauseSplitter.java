package com.claimsaathi.policy;

import com.claimsaathi.extraction.PolicySentences;
import com.claimsaathi.extraction.PolicySentences.Sentence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/** Cuts a policy at its clause numbers, so a limit and its exceptions stay together and can be cited. */
final class ClauseSplitter {
    /** About 170 word pieces: the embedding model ignores everything after 256. */
    private static final int MAX_LENGTH = 700;
    /** Longer lines without a full stop are usually sentences that continue on the next line. */
    private static final int MAX_HEADING_WORDS = 8;
    private static final int EDGE_LINES = 3;

    private ClauseSplitter() {
    }

    static List<Clause> split(List<String> pages) {
        Map<String, String> headings = new HashMap<>();
        List<Clause> clauses = new ArrayList<>();
        Sentence open = null;
        String heading = "";
        StringBuilder text = new StringBuilder();
        String previousSection = null;
        for (Sentence sentence : PolicySentences.split(withoutRunningLines(pages))) {
            boolean sectionStarts = sentence.section() != null && !sentence.section().equals(previousSection);
            previousSection = sentence.section();
            if (open != null && (sentence.page() != open.page() || !Objects.equals(sentence.section(), open.section())
                    || text.length() + sentence.text().length() >= MAX_LENGTH)) {
                close(clauses, open, heading, text);
                open = null;
            }
            if (sectionStarts) {
                headings.remove(sentence.section());
                if (isHeading(sentence.text())) {
                    headings.put(sentence.section(), sentence.text());
                    continue;
                }
            }
            if (open == null) {
                open = sentence;
                heading = headingFor(sentence.section(), headings);
            }
            text.append(text.isEmpty() ? "" : " ").append(sentence.text());
        }
        if (open != null) {
            close(clauses, open, heading, text);
        }
        return clauses;
    }

    private static void close(List<Clause> clauses, Sentence first, String heading, StringBuilder text) {
        String rest = text.toString();
        text.setLength(0);
        // Only a single very long sentence can be over the limit here
        while (rest.length() > MAX_LENGTH) {
            int cut = rest.lastIndexOf(' ', MAX_LENGTH);
            cut = cut > 0 ? cut : MAX_LENGTH;
            clauses.add(new Clause(first.page(), first.section(), heading, rest.substring(0, cut)));
            rest = rest.substring(cut).strip();
        }
        clauses.add(new Clause(first.page(), first.section(), heading, rest));
    }

    private static boolean isHeading(String text) {
        return text.split(" ").length <= MAX_HEADING_WORDS && ".:;,".indexOf(text.charAt(text.length() - 1)) < 0;
    }

    /** For 4.2.1: the headings of 4, 4.2 and 4.2.1, as far as they have one. */
    private static String headingFor(String section, Map<String, String> headings) {
        if (section == null) {
            return "";
        }
        String[] parts = section.split("\\.");
        return IntStream.rangeClosed(1, parts.length).mapToObj(n -> String.join(".", List.of(parts).subList(0, n)))
                .map(headings::get).filter(Objects::nonNull).collect(Collectors.joining(", "));
    }

    /** Page headers and footers repeat on every page, and would otherwise end up inside clauses. */
    private static List<String> withoutRunningLines(List<String> pages) {
        Map<String, Integer> seen = new HashMap<>();
        for (String page : pages) {
            List<String> lines = page.lines().toList();
            IntStream.range(0, lines.size()).filter(i -> atEdge(i, lines.size())).mapToObj(i -> pattern(lines.get(i)))
                    .distinct().forEach(line -> seen.merge(line, 1, Integer::sum));
        }
        int often = Math.max(2, pages.size() / 2 + 1);
        return pages.stream().map(page -> {
            List<String> lines = page.lines().toList();
            return IntStream.range(0, lines.size())
                    .filter(i -> !atEdge(i, lines.size()) || seen.get(pattern(lines.get(i))) < often)
                    .mapToObj(lines::get).collect(Collectors.joining("\n"));
        }).toList();
    }

    private static boolean atEdge(int line, int lines) {
        return line < EDGE_LINES || line >= lines - EDGE_LINES;
    }

    private static String pattern(String line) {
        return line.strip().replaceAll("\\d+", "#");
    }
}
