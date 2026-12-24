package com.claimsaathi.questions;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Decides whether an AI answer may be shown: it must name its clauses and use only numbers found in them. */
final class AnswerCheck {
    private static final Pattern NUMBER = Pattern.compile("\\d[\\d,]*(?:\\.\\d+)?");
    private static final Pattern NUMBER_WORD = Pattern.compile(
            "\\b(two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|fifteen|twenty|thirty|forty|fifty|sixty|ninety|hundred|thousand|lakh|half|double|twice)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final int MAX_LENGTH = 600;

    private AnswerCheck() {
    }

    /** source is the text of the cited clauses. */
    static boolean supported(String answer, List<String> source) {
        if (answer == null || answer.isBlank() || answer.length() > MAX_LENGTH || source.isEmpty()) {
            return false;
        }
        return numbers(String.join("\n", source)).containsAll(numbers(answer));
    }

    /** A small model can say "Yes" and then explain why not. The sentence that follows carries the meaning. */
    static String withoutYesOrNo(String answer) {
        if (answer == null) {
            return null;
        }
        String rest = answer.strip().replaceFirst("(?i)^(yes|no)\\b\\s*[,.;:!-]\\s*", "");
        return rest.isEmpty() ? rest : rest.substring(0, 1).toUpperCase(Locale.ROOT) + rest.substring(1);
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
