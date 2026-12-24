package com.claimsaathi.extraction;

import com.claimsaathi.audit.DeductionReason;
import com.claimsaathi.audit.ItemCategory;

import java.math.BigDecimal;
import java.util.List;

/** What the model is asked for. Every value is a claim to be checked, and any of them may be null. */
final class ModelAnswers {
    record BillRow(String date, String description, ItemCategory category, BigDecimal quantity, BigDecimal amount) {
    }

    /** total is 0 when the page does not show one. */
    record BillPage(List<BillRow> items, BigDecimal total) {
    }

    record DecisionRow(String description, BigDecimal billed, BigDecimal cut, DeductionReason reason, String clause) {
    }

    record DecisionPage(List<DecisionRow> rows, BigDecimal totalCut) {
    }

    /** Sentence numbers, 0 when the policy does not say. */
    record PolicyAnswer(int roomLimitSentence, BigDecimal roomLimitPerDay, int reducedSentence, int exemptSentence) {
    }

    private static final String TEXT = "{\"type\":\"string\"}";
    private static final String NUMBER = "{\"type\":\"number\"}";
    private static final String INTEGER = "{\"type\":\"integer\"}";

    static final String BILL_SCHEMA = object("items", list(object("date", TEXT, "description", TEXT,
            "category", oneOf(ItemCategory.values()), "quantity", NUMBER, "amount", NUMBER)), "total", NUMBER);
    static final String DECISION_SCHEMA = object("rows", list(object("description", TEXT, "billed", NUMBER, "cut", NUMBER,
            "reason", oneOf(DeductionReason.values()), "clause", TEXT)), "totalCut", NUMBER);
    static final String POLICY_SCHEMA = object("roomLimitSentence", INTEGER, "roomLimitPerDay", NUMBER,
            "reducedSentence", INTEGER, "exemptSentence", INTEGER);

    private ModelAnswers() {
    }

    private static String object(String... namesAndTypes) {
        StringBuilder properties = new StringBuilder();
        StringBuilder required = new StringBuilder();
        for (int i = 0; i < namesAndTypes.length; i += 2) {
            String comma = i == 0 ? "" : ",";
            properties.append(comma).append('"').append(namesAndTypes[i]).append("\":").append(namesAndTypes[i + 1]);
            required.append(comma).append('"').append(namesAndTypes[i]).append('"');
        }
        return "{\"type\":\"object\",\"properties\":{" + properties + "},\"required\":[" + required + "]}";
    }

    private static String list(String items) {
        return "{\"type\":\"array\",\"items\":" + items + "}";
    }

    private static String oneOf(Enum<?>[] values) {
        return "{\"type\":\"string\",\"enum\":[\"" + String.join("\",\"",
                java.util.Arrays.stream(values).map(Enum::name).toList()) + "\"]}";
    }
}
