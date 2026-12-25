package com.netra.service;

import dev.langchain4j.memory.ChatMemory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Serializes access to {@link NetraAssistant} across voice and HTTP threads so
 * shared {@link ChatMemory} never experiences concurrent turn interleaving, and
 * provides automatic recovery from Gemini tool-turn structure errors.
 */
@Service
public class NetraConversationService {

    private static final Logger log = LoggerFactory.getLogger(NetraConversationService.class);

    private final NetraAssistant netraAssistant;
    private final ChatMemory chatMemory;

    public NetraConversationService(NetraAssistant netraAssistant, ChatMemory chatMemory) {
        this.netraAssistant = netraAssistant;
        this.chatMemory = chatMemory;
    }

    public synchronized String ask(String userMessage) {
        try {
            return netraAssistant.chat(userMessage);
        } catch (Exception e) {
            if (isTurnCorruptionError(e) && chatMemory != null) {
                log.warn("[ConversationService] Tool turn corruption detected in Gemini memory. Clearing memory and retrying cleanly…");
                chatMemory.clear();
                return netraAssistant.chat(userMessage);
            }
            throw e;
        }
    }

    public synchronized void clearHistory() {
        if (chatMemory != null) {
            chatMemory.clear();
            log.info("[ConversationService] Conversation memory cleared.");
        }
    }

    private boolean isTurnCorruptionError(Throwable e) {
        String msg = e.getMessage();
        return msg != null
                && !msg.toLowerCase().contains("api key")
                && (msg.contains("function call turn") || msg.contains("INVALID_ARGUMENT"));
    }
}
