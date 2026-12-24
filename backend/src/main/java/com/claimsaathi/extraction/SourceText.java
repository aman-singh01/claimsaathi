package com.claimsaathi.extraction;

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Answers whether a value the model returned is really in the document. */
final class SourceText {
    private static final Pattern NUMBER = Pattern.compile("\\d[\\d,]{0,20}(?:\\.\\d{1,3})?");
    private final Set<BigDecimal> numbers = new HashSet<>();
    private final Set<BigDecimal> unsure = new HashSet<>();
    private final String words;

    SourceText(List<String> pages) {
        this(pages, List.of());
    }

    SourceText(List<String> pages, List<String> unsureWords) {
        String text = String.join("\n", pages);
        words = normalise(text);
        collect(text, numbers);
        unsureWords.forEach(word -> collect(word, unsure));
    }

    private static void collect(String text, Set<BigDecimal> into) {
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) {
            into.add(new BigDecimal(matcher.group().replace(",", "")).stripTrailingZeros());
        }
    }

    boolean has(BigDecimal number) {
        return numbers.contains(number.stripTrailingZeros());
    }

    /** The number was hard to read in a scan. */
    boolean unsure(BigDecimal number) {
        return unsure.contains(number.stripTrailingZeros());
    }

    boolean has(String phrase) {
        return words.contains(normalise(phrase));
    }

    static String normalise(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }
}
