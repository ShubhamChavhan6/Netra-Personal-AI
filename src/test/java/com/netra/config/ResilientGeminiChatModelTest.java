package com.netra.config;

import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.Response;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ResilientGeminiChatModelTest {

    @Test
    void testFailoverToFallbackWhenPrimaryThrows503OrTimeout() {
        AtomicInteger primaryCalls = new AtomicInteger(0);
        AtomicInteger fallbackCalls = new AtomicInteger(0);

        ChatLanguageModel primary = new ChatLanguageModel() {
            @Override
            public Response<AiMessage> generate(java.util.List<dev.langchain4j.data.message.ChatMessage> messages) {
                primaryCalls.incrementAndGet();
                throw new RuntimeException("UNAVAILABLE (code 503) high demand");
            }

            @Override
            public ChatResponse chat(ChatRequest request) {
                primaryCalls.incrementAndGet();
                throw new RuntimeException("UNAVAILABLE (code 503) high demand");
            }
        };

        ChatLanguageModel fallback = new ChatLanguageModel() {
            @Override
            public Response<AiMessage> generate(java.util.List<dev.langchain4j.data.message.ChatMessage> messages) {
                fallbackCalls.incrementAndGet();
                return Response.from(AiMessage.from("Fallback OK"));
            }

            @Override
            public ChatResponse chat(ChatRequest request) {
                fallbackCalls.incrementAndGet();
                return ChatResponse.builder().aiMessage(AiMessage.from("Fallback OK")).build();
            }
        };

        ResilientGeminiChatModel resilient = new ResilientGeminiChatModel(primary, fallback, "primary", "fallback");
        assertEquals("Fallback OK", resilient.generate("hello"));
        assertEquals(2, primaryCalls.get(), "Primary should be retried once before failing over");
        assertEquals(1, fallbackCalls.get());
    }
}
