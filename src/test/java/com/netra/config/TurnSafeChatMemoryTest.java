package com.netra.config;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TurnSafeChatMemoryTest {

    @Test
    void testEvictsCompleteTurnsAndNeverOrphansToolCalls() {
        TurnSafeChatMemory memory = new TurnSafeChatMemory(6);
        memory.add(SystemMessage.from("You are NETRA."));

        // Turn 1 (4 messages: User -> AI(toolCall) -> ToolResult -> AI)
        ToolExecutionRequest req1 = ToolExecutionRequest.builder()
                .id("call-1")
                .name("launchApp")
                .arguments("{\"appName\":\"Chrome\"}")
                .build();
        memory.add(UserMessage.from("Open Chrome"));
        memory.add(AiMessage.from(req1));
        memory.add(ToolExecutionResultMessage.from(req1, "Launched Chrome"));
        memory.add(AiMessage.from("Opened Chrome."));

        // Turn 2 (2 messages: pushes total to 1 + 4 + 2 = 7 > 6)
        memory.add(UserMessage.from("Hi Netra"));
        memory.add(AiMessage.from("Hello Chief."));

        List<ChatMessage> msgs = memory.messages();
        assertEquals(3, msgs.size(), "System + Turn 2 should remain after evicting complete Turn 1");
        assertTrue(msgs.get(0) instanceof SystemMessage);
        assertTrue(msgs.get(1) instanceof UserMessage, "First non-system message must always be a UserMessage");
        assertEquals("Hi Netra", ((UserMessage) msgs.get(1)).singleText());
        assertTrue(msgs.get(2) instanceof AiMessage);
    }

    @Test
    void testGuardsAgainstLeadingOrphanedAiMessage() {
        TurnSafeChatMemory memory = new TurnSafeChatMemory(5);
        memory.add(SystemMessage.from("System"));
        memory.add(AiMessage.from("Orphaned AI"));

        assertEquals(1, memory.messages().size());
        assertTrue(memory.messages().get(0) instanceof SystemMessage);
    }
}
