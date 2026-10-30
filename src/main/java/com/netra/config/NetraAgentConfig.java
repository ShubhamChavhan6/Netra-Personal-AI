package com.netra.config;

import com.netra.service.NetraAssistant;
import com.netra.tools.DesktopActionTool;
import com.netra.tools.LocalFileFinderTool;
import com.netra.tools.ScreenVisionTool;
import com.netra.tools.SystemTools;
import com.netra.tools.WebSearchTool;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.service.AiServices;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Central NETRA agent configuration.
 *
 * Wires together:
 *   - Gemini 1.5 Flash chat model (via Google AI SDK)
 *   - Sliding-window conversation memory (last 15 messages)
 *   - ScreenVisionTool, SystemTools, and WebSearchTool (with DuckDuckGo/Tavily)
 *   - LangChain4j AiServices builder that generates the NetraAssistant implementation
 */
@Configuration
public class NetraAgentConfig {

    @Value("${netra.gemini.api-key}")
    private String geminiApiKey;

    @Value("${netra.gemini.model-name:gemini-3.5-flash-lite}")
    private String modelName;

    @Value("${netra.memory.window-size:15}")
    private int memoryWindowSize;

    @Value("${netra.tavily.api-key:}")
    private String tavilyApiKey;

    // ── Tool Beans ────────────────────────────────────────────────────────────

    @Bean
    public ScreenVisionTool screenVisionTool(GoogleAiGeminiChatModel chatModel) {
        return new ScreenVisionTool(chatModel);
    }

    @Bean
    public SystemTools systemTools() {
        return new SystemTools();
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

    // ── LLM & Memory Beans ───────────────────────────────────────────────────

    @Bean
    public GoogleAiGeminiChatModel geminiChatModel() {
        return GoogleAiGeminiChatModel.builder()
                .apiKey(geminiApiKey)
                .modelName(modelName)
                .timeout(java.time.Duration.ofSeconds(60))
                .maxRetries(3)
                .build();
    }

    @Bean
    public MessageWindowChatMemory chatMemory() {
        return MessageWindowChatMemory.withMaxMessages(memoryWindowSize);
    }

    // ── Agent Assembly ───────────────────────────────────────────────────────

    @Bean
    public NetraAssistant netraAssistant(
            GoogleAiGeminiChatModel chatModel,
            MessageWindowChatMemory memory,
            ScreenVisionTool screenVisionTool,
            WebSearchTool webSearchTool,
            LocalFileFinderTool localFileFinderTool,
            DesktopActionTool desktopActionTool) {

        // NOTE: SystemTools is intentionally excluded here — its findFile, launchApp, and
        // openUrl methods are fully covered by LocalFileFinderTool and DesktopActionTool.
        // Registering both would give the LLM duplicate tool descriptions, causing
        // ambiguous tool selection and unreliable behaviour.
        return AiServices.builder(NetraAssistant.class)
                .chatLanguageModel(chatModel)
                .chatMemory(memory)
                .tools(screenVisionTool, webSearchTool, localFileFinderTool, desktopActionTool)
                .build();
    }
}
