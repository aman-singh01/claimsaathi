package com.claimsaathi.extraction;

import com.claimsaathi.shared.AppProperties;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
class OllamaLanguageModel implements LanguageModel {
    /** Shared by prompt and answer. Larger values need more memory. */
    private static final int CONTEXT_TOKENS = 6144;
    private static final int MAX_ANSWER_TOKENS = 3000;

    private final OllamaChatModel chat;
    private final String model;

    OllamaLanguageModel(OllamaChatModel chat, AppProperties properties) {
        this.chat = chat;
        this.model = properties.aiModel();
    }

    @Override
    public String name() {
        return model;
    }

    @Override
    public Answer ask(String instructions, String document, String jsonSchema) {
        OllamaChatOptions options = OllamaChatOptions.builder().model(model).temperature(0.0)
                .numCtx(CONTEXT_TOKENS).numPredict(MAX_ANSWER_TOKENS).outputSchema(jsonSchema).build();
        ChatResponse response = chat.call(new Prompt(List.of(new SystemMessage(instructions), new UserMessage(document)), options));
        var usage = response.getMetadata().getUsage();
        String text = response.getResult() == null ? "" : response.getResult().getOutput().getText();
        return new Answer(text == null ? "" : text, usage.getPromptTokens(), usage.getCompletionTokens());
    }
}
