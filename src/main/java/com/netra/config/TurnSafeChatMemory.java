package com.netra.config;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;

import java.util.ArrayList;
import java.util.List;

/**
 * Thread-safe sliding-window {@link ChatMemory} that only evicts complete
 * user-turn groups (starting at a {@link UserMessage} boundary).
 *
 * Prevents Gemini 400 INVALID_ARGUMENT errors caused when a standard message window
 * evicts a UserMessage while leaving its subsequent AiMessage(toolCall) or
 * ToolExecutionResultMessage orphaned right after SystemMessage.
 */
public class TurnSafeChatMemory implements ChatMemory {

    private final Object id;
    private final int maxMessages;
    private SystemMessage systemMessage;
    private final List<ChatMessage> history = new ArrayList<>();

    public TurnSafeChatMemory(int maxMessages) {
        this("default", maxMessages);
    }

    public TurnSafeChatMemory(Object id, int maxMessages) {
        if (maxMessages < 2) {
            throw new IllegalArgumentException("maxMessages must be at least 2");
        }
        this.id = id;
        this.maxMessages = maxMessages;
    }

    @Override
    public Object id() {
        return id;
    }

    @Override
    public synchronized void add(ChatMessage message) {
        if (message == null) {
            return;
        }
        if (message instanceof SystemMessage sys) {
            this.systemMessage = sys;
            return;
        }

        // Guard: ensure history never begins with an orphaned AI/Tool message
        if (history.isEmpty() && !(message instanceof UserMessage)) {
            return;
        }

        history.add(message);
        evictOldestCompleteTurns();
    }

    @Override
    public synchronized List<ChatMessage> messages() {
        List<ChatMessage> result = new ArrayList<>(history.size() + 1);
        if (systemMessage != null) {
            result.add(systemMessage);
        }
        result.addAll(history);
        return result;
    }

    @Override
    public synchronized void clear() {
        history.clear();
    }

    private void evictOldestCompleteTurns() {
        int systemOffset = (systemMessage != null) ? 1 : 0;
        while (history.size() + systemOffset > maxMessages) {
            // Find the start of the next user turn after index 0
            int nextUserIndex = -1;
            for (int i = 1; i < history.size(); i++) {
                if (history.get(i) instanceof UserMessage) {
                    nextUserIndex = i;
                    break;
                }
            }
            if (nextUserIndex <= 0) {
                // Only one active turn in memory; keep it intact until the next user turn arrives
                break;
            }
            history.subList(0, nextUserIndex).clear();
        }
    }
}
