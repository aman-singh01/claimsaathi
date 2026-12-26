package com.claimsaathi.extraction;

/** The only door to an AI model, so it can be swapped or faked. */
public interface LanguageModel {
    record Answer(String json, int tokensIn, int tokensOut) {
    }

    String name();

    /**
     * Returns JSON shaped by the schema. It may be cut short, and its content must not be trusted.
     *
     * @throws RuntimeException when the model cannot be reached, which is worth retrying
     */
    Answer ask(String instructions, String document, String jsonSchema);

    /** Marks text as data. The text cannot contain the markers itself, or it could seem to end early and go on as instructions. */
    static String data(String marker, String text) {
        return "<" + marker + ">\n" + text.replaceAll("(?i)<\\s*/?\\s*(document|clauses|question)\\b[^<>]{0,50}>", " ").strip() + "\n</" + marker + ">";
    }
}
