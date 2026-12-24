package com.claimsaathi.extraction;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Splits a policy into numbered sentences, each with its page and clause number. */
public final class PolicySentences {
    /** section is the nearest clause number at or before the sentence, or null. */
    public record Sentence(int page, String section, String text) {
    }

    /** "4.2 Text", "4. Text" or "4 Text". A line such as "30 days" or "2.5 times" is not a clause number. */
    private static final Pattern NUMBERED = Pattern.compile("^(\\d{1,2}(?:\\.\\d{1,2})*)[.)]?\\s+([^a-z\\s].*)$");
    private static final Pattern RELEVANT = Pattern.compile(
            "room|proportion|per day|associated? medical|reduced|deduct", Pattern.CASE_INSENSITIVE);
    private static final int MAX_SENTENCES = 80;
    private static final int MAX_LENGTH = 600;

    private PolicySentences() {
    }

    public static List<Sentence> split(List<String> pages) {
        List<Sentence> sentences = new ArrayList<>();
        String section = null;
        for (int page = 1; page <= pages.size(); page++) {
            StringBuilder current = new StringBuilder();
            for (String raw : pages.get(page - 1).split("\\R")) {
                String line = raw.strip().replaceAll("\\s+", " ");
                if (line.isEmpty()) {
                    continue;
                }
                if (!current.isEmpty() && !continues(current, line)) {
                    section = add(sentences, page, section, current);
                }
                current.append(current.isEmpty() ? "" : " ").append(line);
            }
            section = add(sentences, page, section, current);
        }
        return sentences;
    }

    /** Wrapped lines carry on in lower case, with a plain number, or after a comma. */
    private static boolean continues(StringBuilder current, String next) {
        char last = current.charAt(current.length() - 1);
        boolean ended = ".:;!?".indexOf(last) >= 0;
        return last == ',' || last == '-' || !ended && (Character.isLowerCase(next.charAt(0))
                || Character.isDigit(next.charAt(0)) && !NUMBERED.matcher(next).matches());
    }

    private static String add(List<Sentence> sentences, int page, String section, StringBuilder text) {
        String found = section;
        // A full stop ends a sentence only before a capital letter, which keeps "Rs. 5,000" whole
        for (String part : text.toString().split("(?<=[a-z)][.])\\s+(?=[A-Z])")) {
            Matcher numbered = NUMBERED.matcher(part);
            if (numbered.matches()) {
                found = numbered.group(1);
                part = numbered.group(2);
            }
            if (!part.isBlank()) {
                sentences.add(new Sentence(page, found, part));
            }
        }
        text.setLength(0);
        return found;
    }

    /** Long policies do not fit in the model, so only sentences that could matter are kept. */
    static List<Sentence> relevant(List<Sentence> all) {
        return all.stream().filter(s -> s.text().length() <= MAX_LENGTH && RELEVANT.matcher(s.text()).find())
                .limit(MAX_SENTENCES).toList();
    }

    static String number(List<Sentence> sentences) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < sentences.size(); i++) {
            text.append('[').append(i + 1).append("] ").append(sentences.get(i).text()).append('\n');
        }
        return text.toString();
    }

    static boolean mentions(String text, String... words) {
        String lower = text.toLowerCase(Locale.ROOT);
        for (String word : words) {
            if (lower.contains(word)) {
                return true;
            }
        }
        return false;
    }
}
