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
}
