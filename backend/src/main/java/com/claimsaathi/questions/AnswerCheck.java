package com.claimsaathi.questions;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Decides whether an AI answer may be shown: it must name its clauses and use only numbers and web or email addresses found in them. */
final class AnswerCheck {
    private static final Pattern NUMBER = Pattern.compile("\\d[\\d,]*(?:\\.\\d+)?");
    private static final Pattern NUMBER_WORD = Pattern.compile(
            "\\b(two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty|fifty|sixty|ninety|hundred|thousand|lakh|half|double|twice)\\b",
            Pattern.CASE_INSENSITIVE);
    /** A name with dots, with or without a mailbox. "covered.Medicines" is only a missing space. */
    private static final Pattern ADDRESS = Pattern.compile("(?:[\\w.+-]{1,64}@)?\\b[\\w-]{1,63}(?:\\.[\\w-]{1,63}){0,5}\\.(?:[a-z]{2,24}|[A-Z]{2,24})\\b");
    private static final int MAX_LENGTH = 600;

    private AnswerCheck() {
    }

    /** source is the text of the cited clauses. */
    static boolean supported(String answer, List<String> source) {
        if (answer == null || answer.isBlank() || answer.length() > MAX_LENGTH || source.isEmpty()) {
            return false;
        }
        String clauses = String.join("\n", source);
        return numbers(clauses).containsAll(numbers(answer)) && addresses(clauses).containsAll(addresses(answer));
    }

    /** A small model can say "Yes" and then explain why not. The sentence that follows carries the meaning. */
    static String withoutYesOrNo(String answer) {
        if (answer == null) {
            return null;
        }
        String rest = answer.strip().replaceFirst("(?i)^(yes|no)\\b\\s*[,.;:!-]\\s*", "");
        return rest.isEmpty() ? rest : rest.substring(0, 1).toUpperCase(Locale.ROOT) + rest.substring(1);
    }

    private static Set<String> addresses(String text) {
        return ADDRESS.matcher(text).results().map(m -> m.group().toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
    }

    private static Set<String> numbers(String text) {
        Set<String> found = new HashSet<>();
        Matcher digits = NUMBER.matcher(text);
        while (digits.find()) {
            found.add(digits.group().replace(",", "").replaceAll("\\.0+$", ""));
        }
        Matcher words = NUMBER_WORD.matcher(text);
        while (words.find()) {
            found.add(words.group().toLowerCase(Locale.ROOT));
        }
        return found;
    }
}
