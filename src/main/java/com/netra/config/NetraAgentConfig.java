package com.netra.config;

import com.netra.service.NetraAssistant;
import com.netra.tools.DesktopActionTool;
import com.netra.tools.LocalFileFinderTool;
import com.netra.tools.MediaAndSystemTool;
import com.netra.tools.ScreenVisionTool;
import com.netra.tools.WebSearchTool;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.output.Response;
import dev.langchain4j.service.AiServices;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import java.util.List;

/**
 * Central NETRA agent configuration.
 *
 * Wires together:
 *   - Gemini chat model (via Google AI SDK) with automatic failover
 *   - Turn-safe sliding-window conversation memory
 *   - ScreenVisionTool, WebSearchTool, LocalFileFinderTool, DesktopActionTool, and MediaAndSystemTool
 *   - LangChain4j AiServices builder that generates the NetraAssistant implementation
 */
@Configuration
public class NetraAgentConfig {

    private static final Logger log = LoggerFactory.getLogger(NetraAgentConfig.class);

    @Value("${netra.gemini.api-key:}")
    private String geminiApiKey;

    @Value("${netra.gemini.model-name:gemini-3.5-flash-lite}")
    private String modelName;

    @Value("${netra.gemini.fallback-model-name:gemini-flash-latest}")
    private String fallbackModelName;

    @Value("${netra.gemini.temperature:0.3}")
    private double temperature;

    @Value("${netra.gemini.max-output-tokens:256}")
    private int maxOutputTokens;

    @Value("${netra.gemini.timeout-seconds:20}")
    private int timeoutSeconds;

    @Value("${netra.memory.window-size:20}")
    private int memoryWindowSize;

    @Value("${netra.tavily.api-key:}")
    private String tavilyApiKey;

    // ── Tool Beans ────────────────────────────────────────────────────────────

    @Bean
    public ScreenVisionTool screenVisionTool(ChatLanguageModel chatModel) {
        return new ScreenVisionTool(chatModel);
    }

    @Bean
    public WebSearchTool webSearchTool() {
        return new WebSearchTool(tavilyApiKey);
    }

    @Bean
    public LocalFileFinderTool localFileFinderTool() {
        return new LocalFileFinderTool();
    }

    @Bean
    public DesktopActionTool desktopActionTool() {
        return new DesktopActionTool();
    }

    @Bean
    public MediaAndSystemTool mediaAndSystemTool() {
        return new MediaAndSystemTool();
    }

    // ── LLM & Memory Beans ───────────────────────────────────────────────────

    @Bean
    @Primary
    public ChatLanguageModel geminiChatModel() {
        String key = geminiApiKey == null ? "" : geminiApiKey.trim();
        if (key.isEmpty()) {
            log.warn("[NetraAgentConfig] GEMINI_API_KEY is not configured. Running in offline fallback mode.");
            return new OfflineFallbackChatModel();
        }

        GoogleAiGeminiChatModel primary = GoogleAiGeminiChatModel.builder()
                .apiKey(key)
                .modelName(modelName)
                .temperature(temperature)
                .maxOutputTokens(maxOutputTokens)
                .timeout(java.time.Duration.ofSeconds(timeoutSeconds))
                .maxRetries(1)
                .build();

        GoogleAiGeminiChatModel fallback = GoogleAiGeminiChatModel.builder()
                .apiKey(key)
                .modelName(fallbackModelName)
                .temperature(temperature)
                .maxOutputTokens(maxOutputTokens)
                .timeout(java.time.Duration.ofSeconds(timeoutSeconds))
                .maxRetries(1)
                .build();

        return new ResilientGeminiChatModel(primary, fallback, modelName, fallbackModelName);
    }

    /** Safe no-key fallback model so NETRA starts cleanly without requiring API keys. */
    private static class OfflineFallbackChatModel implements ChatLanguageModel {
        private static final String OFFLINE_REPLY =
                "NETRA is running in offline mode because no Gemini API key is configured on this backend. "
                + "Set GEMINI_API_KEY on the server or connect to a configured NETRA backend in Settings.";

        @Override
        public Response<AiMessage> generate(List<ChatMessage> messages) {
            return Response.from(AiMessage.from(OFFLINE_REPLY));
        }

        @Override
        public ChatResponse chat(ChatRequest chatRequest) {
            return ChatResponse.builder().aiMessage(AiMessage.from(OFFLINE_REPLY)).build();
        }
    }

    @Bean
    public ChatMemory chatMemory() {
        return new TurnSafeChatMemory(memoryWindowSize);
    }

    // ── Agent Assembly ───────────────────────────────────────────────────────

    @Bean
    public NetraAssistant netraAssistant(
            ChatLanguageModel chatModel,
            ChatMemory memory,
            ScreenVisionTool screenVisionTool,
            WebSearchTool webSearchTool,
            LocalFileFinderTool localFileFinderTool,
            DesktopActionTool desktopActionTool,
            MediaAndSystemTool mediaAndSystemTool) {

        return AiServices.builder(NetraAssistant.class)
                .chatLanguageModel(chatModel)
                .chatMemory(memory)
                .tools(screenVisionTool, webSearchTool, localFileFinderTool, desktopActionTool, mediaAndSystemTool)
                .build();
    }
}
