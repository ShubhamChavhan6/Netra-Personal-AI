package com.netra.controller;

import com.netra.config.TurnSafeChatMemory;
import com.netra.service.GroqTranscriptionService;
import com.netra.service.NetraAssistant;
import com.netra.service.NetraConversationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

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
        AgentController.HealthResponse body = response.getBody();
        assertNotNull(body);
        assertEquals("online", body.status());
        assertEquals("NETRA", body.agent());
        assertEquals("1.0.0", body.version());
    }

    @Test
    void testChatEndpointWithEmptyMessageReturnsBadRequest() {
        AgentController.ChatRequest emptyRequest = new AgentController.ChatRequest("   ");
        ResponseEntity<AgentController.ChatResponse> response = controller.chat(emptyRequest);
        assertNotNull(response);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        AgentController.ChatResponse body = response.getBody();
        assertNotNull(body);
        assertEquals("error", body.status());
    }

    @Test
    void testChatEndpointReturnsReplyAndClearChatResetsMemory() {
        ResponseEntity<AgentController.ChatResponse> chatRes =
                controller.chat(new AgentController.ChatRequest("Hello"));
        assertEquals(HttpStatus.OK, chatRes.getStatusCode());
        AgentController.ChatResponse chatBody = chatRes.getBody();
        assertNotNull(chatBody);
        assertEquals("ok", chatBody.status());
        assertEquals("Echo: Hello", chatBody.reply());

        ResponseEntity<Map<String, String>> clearRes = controller.clearChat();
        assertEquals(HttpStatus.OK, clearRes.getStatusCode());
        Map<String, String> clearBody = clearRes.getBody();
        assertNotNull(clearBody);
        assertEquals("cleared", clearBody.get("status"));
        assertTrue(memory.messages().isEmpty());
    }

    @Test
    void testTranscribeEndpointReturnsServiceUnavailableWithoutGroqKey() {
        GroqTranscriptionService unconfigured = new GroqTranscriptionService("", "whisper-large-v3");
        AgentController withStt = new AgentController(
                msg -> "ok", null, null, new NetraConversationService(msg -> "ok", memory), unconfigured);
        MockMultipartFile emptyAudio = new MockMultipartFile(
                "file", "clip.wav", "audio/wav", new byte[0]);
        ResponseEntity<Map<String, String>> emptyRes = withStt.transcribe(emptyAudio);
        assertEquals(HttpStatus.BAD_REQUEST, emptyRes.getStatusCode());

        MockMultipartFile audio = new MockMultipartFile(
                "file", "clip.wav", "audio/wav", new byte[1024]);
        ResponseEntity<Map<String, String>> res = withStt.transcribe(audio);
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, res.getStatusCode());
        Map<String, String> body = res.getBody();
        assertNotNull(body);
        assertTrue(body.get("error").contains("not configured"));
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
