package com.claimsaathi.extraction;

import com.claimsaathi.audit.ItemCategory;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Finds the charges a policy sentence names. A word list, because the model proved unreliable at this. */
final class ChargeWords {
    private static final Map<ItemCategory, Pattern> WORDS = new EnumMap<>(Map.of(
            ItemCategory.DOCTOR, words("doctors?|surgeons?|surgical fees|consultants?|consultation|specialists?|medical practitioners?|anaesthetists?"),
            ItemCategory.NURSING, words("nursing|nurses?"),
            ItemCategory.OPERATION_THEATRE, words("operation theatre|operating theatre|operating room|OT charges"),
            ItemCategory.PHARMACY, words("pharmacy|medicines?|drugs?"),
            ItemCategory.CONSUMABLES, words("consumables?"),
            ItemCategory.DIAGNOSTICS, words("diagnostics?|diagnostic tests?|laboratory|radiology"),
            ItemCategory.IMPLANT, words("implants?|medical devices?|prosthes[ie]s|stents?"),
            ItemCategory.ICU, words("ICU|intensive care")));

    private ChargeWords() {
    }

    private static Pattern words(String alternatives) {
        return Pattern.compile("\\b(?:" + alternatives + ")\\b", Pattern.CASE_INSENSITIVE);
    }

    static Set<ItemCategory> in(String sentence) {
        Set<ItemCategory> found = EnumSet.noneOf(ItemCategory.class);
        WORDS.forEach((category, pattern) -> {
            if (pattern.matcher(sentence).find()) {
                found.add(category);
            }
        });
        return found;
    }
}
