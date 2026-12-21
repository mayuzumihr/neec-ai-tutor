package jp.neec.aitutor.llm;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.google.genai.common.GoogleGenAiThinkingLevel;
import org.springframework.stereotype.Component;

/** Vertex AI の Gemini（spring.ai.google.genai.* で接続先を設定） */
@Component
public class GoogleGenAiProvider implements LlmProvider {

    private final GoogleGenAiChatModel chatModel;

    public GoogleGenAiProvider(GoogleGenAiChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @Override
    public String id() {
        return "google-genai";
    }

    @Override
    public ChatClient.Builder clientBuilder(LlmProperties.Tier tier) {
        var options = GoogleGenAiChatOptions.builder().model(tier.model());
        if (tier.thinkingLevel() != null && !tier.thinkingLevel().isBlank()) {
            options.thinkingLevel(GoogleGenAiThinkingLevel.valueOf(tier.thinkingLevel().strip().toUpperCase()));
        }
        return ChatClient.builder(chatModel).defaultOptions(options);
    }
}
