package com.netra.controller;

import com.netra.config.TurnSafeChatMemory;
import com.netra.service.NetraAssistant;
import com.netra.service.NetraConversationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class AgentControllerTest {

    private AgentController controller;
    private TurnSafeChatMemory memory;

    @BeforeEach
    void setUp() {
        memory = new TurnSafeChatMemory(10);
        NetraAssistant assistant = message -> "Echo: " + message;
        NetraConversationService conversationService = new NetraConversationService(assistant, memory);
        controller = new AgentController(assistant, null, null, conversationService);
    }

    @Test
    void testHealthEndpointReturnsOnlineStatus() {
        ResponseEntity<AgentController.HealthResponse> response = controller.health();
        assertNotNull(response);
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("online", response.getBody().status());
        assertEquals("NETRA", response.getBody().agent());
        assertEquals("1.0.0", response.getBody().version());
    }

    @Test
    void testChatEndpointWithEmptyMessageReturnsBadRequest() {
        AgentController.ChatRequest emptyRequest = new AgentController.ChatRequest("   ");
        ResponseEntity<AgentController.ChatResponse> response = controller.chat(emptyRequest);
        assertNotNull(response);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("error", response.getBody().status());
    }

    @Test
    void testChatEndpointReturnsReplyAndClearChatResetsMemory() {
        ResponseEntity<AgentController.ChatResponse> chatRes =
                controller.chat(new AgentController.ChatRequest("Hello"));
        assertEquals(HttpStatus.OK, chatRes.getStatusCode());
        assertNotNull(chatRes.getBody());
        assertEquals("ok", chatRes.getBody().status());
        assertEquals("Echo: Hello", chatRes.getBody().reply());

        ResponseEntity<Map<String, String>> clearRes = controller.clearChat();
        assertEquals(HttpStatus.OK, clearRes.getStatusCode());
        assertEquals("cleared", clearRes.getBody().get("status"));
        assertTrue(memory.messages().isEmpty());
    }

    @Test
    void testConversationServiceRecoversOnInvalidArgument() {
        AtomicInteger attempts = new AtomicInteger(0);
        NetraAssistant flakyAssistant = msg -> {
            if (attempts.incrementAndGet() == 1) {
                throw new RuntimeException("INVALID_ARGUMENT: function call turn mismatch");
            }
            return "Recovered: " + msg;
        };
        NetraConversationService svc = new NetraConversationService(flakyAssistant, new TurnSafeChatMemory(10));
        assertEquals("Recovered: Open Chrome", svc.ask("Open Chrome"));
        assertEquals(2, attempts.get());
    }
}
