package com.netra.config;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.chat.ChatLanguageModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.Response;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Wraps the primary Gemini {@link ChatLanguageModel} with automatic retry and
 * model failover so transient 503 UNAVAILABLE spikes or OkHttp read timeouts on
 * one Gemini tier transparently fail over to the fallback model.
 */
public class ResilientGeminiChatModel implements ChatLanguageModel {

    private static final Logger log = LoggerFactory.getLogger(ResilientGeminiChatModel.class);

    private final ChatLanguageModel primary;
    private final ChatLanguageModel fallback;
    private final String primaryName;
    private final String fallbackName;

    public ResilientGeminiChatModel(
            ChatLanguageModel primary,
            ChatLanguageModel fallback,
            String primaryName,
            String fallbackName) {
        this.primary = primary;
        this.fallback = fallback;
        this.primaryName = primaryName;
        this.fallbackName = fallbackName;
    }

    @Override
    public Response<AiMessage> generate(List<ChatMessage> messages) {
        return executeWithFailover(
                () -> primary.generate(messages),
                () -> fallback.generate(messages)
        );
    }

    @Override
    public Response<AiMessage> generate(List<ChatMessage> messages, List<ToolSpecification> toolSpecifications) {
        return executeWithFailover(
                () -> primary.generate(messages, toolSpecifications),
                () -> fallback.generate(messages, toolSpecifications)
        );
    }

    @Override
    public Response<AiMessage> generate(List<ChatMessage> messages, ToolSpecification toolSpecification) {
        return executeWithFailover(
                () -> primary.generate(messages, toolSpecification),
                () -> fallback.generate(messages, toolSpecification)
        );
    }

    @Override
    public ChatResponse chat(ChatRequest chatRequest) {
        return executeWithFailover(
                () -> primary.chat(chatRequest),
                () -> fallback.chat(chatRequest)
        );
    }

    @Override
    public Set<Capability> supportedCapabilities() {
        return primary.supportedCapabilities();
    }

    private <T> T executeWithFailover(Supplier<T> primaryCall, Supplier<T> fallbackCall) {
        try {
            return primaryCall.get();
        } catch (RuntimeException primaryErr) {
            if (!isTransientFailure(primaryErr)) {
                throw primaryErr;
            }
            log.warn("[ResilientGemini] Primary model '{}' failed transiently ({}). Retrying once…",
                    primaryName, primaryErr.getMessage());
            sleepQuietly(350);
            try {
                return primaryCall.get();
            } catch (RuntimeException retryErr) {
                if (fallback != null && isTransientFailure(retryErr)) {
                    log.warn("[ResilientGemini] Primary '{}' retry failed ({}). Failing over to '{}'…",
                            primaryName, retryErr.getMessage(), fallbackName);
                    return fallbackCall.get();
                }
                throw retryErr;
            }
        }
    }

    private boolean isTransientFailure(Throwable err) {
        Throwable cur = err;
        while (cur != null) {
            String msg = cur.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase();
                if (lower.contains("503")
                        || lower.contains("unavailable")
                        || lower.contains("429")
                        || lower.contains("resource_exhausted")
                        || lower.contains("timeout")
                        || lower.contains("high demand")
                        || lower.contains("gemini api endpoint")) {
                    return true;
                }
            }
            cur = cur.getCause();
        }
        return false;
    }

    private void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
