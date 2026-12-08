package com.netra.controller;

import com.netra.service.NetraAssistant;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.netra.service.AlwaysListeningVoiceService;
import com.netra.service.NetraConversationService;
import com.netra.ui.FloatingStatusCapsule;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.Map;

/**
 * AgentController — NETRA's HTTP API layer.
 *
 * Exposes endpoints:
 *   POST /api/chat         → Text chat message → AI response
 *   GET  /api/health       → Liveness probe (verifies agent is ready)
 *   POST /api/voice/stop   → Interrupts active speech and resets listener
 *   POST /api/voice/sleep  → Puts voice listener into sleep mode
 *   POST /api/voice/wake   → Wakes voice listener up
 *   GET  /api/voice/status → Returns current voice listener state
 */
@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")   // Allow the dashboard to call from any origin during dev
public class AgentController {

    private static final Logger log = LoggerFactory.getLogger(AgentController.class);

    private final NetraAssistant netraAssistant;
    private final AlwaysListeningVoiceService voiceService;
    private final FloatingStatusCapsule statusCapsule;
    private final NetraConversationService conversationService;

    public AgentController(NetraAssistant netraAssistant, AlwaysListeningVoiceService voiceService, FloatingStatusCapsule statusCapsule) {
        this(netraAssistant, voiceService, statusCapsule, new NetraConversationService(netraAssistant, null));
    }

    @Autowired
    public AgentController(
            NetraAssistant netraAssistant,
            AlwaysListeningVoiceService voiceService,
            FloatingStatusCapsule statusCapsule,
            NetraConversationService conversationService) {
        this.netraAssistant = netraAssistant;
        this.voiceService = voiceService;
        this.statusCapsule = statusCapsule;
        this.conversationService = conversationService;
    }

    // ── Request / Response Records ────────────────────────────────────────────

    public record ChatRequest(
            @JsonProperty("message") String message
    ) {}

    public record ChatResponse(
            @JsonProperty("reply") String reply,
            @JsonProperty("status") String status
    ) {}

    public record HealthResponse(
            @JsonProperty("status") String status,
            @JsonProperty("agent") String agent,
            @JsonProperty("version") String version
    ) {}

    // ── Endpoints ─────────────────────────────────────────────────────────────

    /**
     * Primary chat endpoint. Accepts a user message and returns NETRA's reply.
     * The LangChain4j agent handles tool orchestration, memory, and Gemini calls
     * internally — this controller is deliberately thin.
     */
    @PostMapping(
        value = "/chat",
        consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE
    )
    public ResponseEntity<ChatResponse> chat(@RequestBody ChatRequest request) {
        if (request.message() == null || request.message().isBlank()) {
            return ResponseEntity.badRequest()
                    .body(new ChatResponse("Please say something first.", "error"));
        }

        log.info("[AgentController] Received message: \"{}\"", request.message());
        if (statusCapsule != null) {
            statusCapsule.setState(FloatingStatusCapsule.CapsuleState.THINKING);
        }

        try {
            String reply = conversationService != null
                    ? conversationService.ask(request.message())
                    : netraAssistant.chat(request.message());
            log.info("[AgentController] Reply generated ({} chars).", reply.length());
            return ResponseEntity.ok(new ChatResponse(reply, "ok"));

        } catch (Exception e) {
            log.error("[AgentController] Agent error: {}", e.getMessage(), e);
            return ResponseEntity.internalServerError()
                    .body(new ChatResponse(
                        "NETRA encountered an error: " + e.getMessage() +
                        ". Check server logs for details.",
                        "error"
                    ));
        } finally {
            if (statusCapsule != null && (voiceService == null
                    || "STANDBY".equals(voiceService.getCurrentState())
                    || "SLEEPING".equals(voiceService.getCurrentState()))) {
                statusCapsule.setState(FloatingStatusCapsule.CapsuleState.IDLE);
            }
        }
    }

    /**
     * Clears the shared conversation memory.
     */
    @PostMapping("/chat/clear")
    public ResponseEntity<Map<String, String>> clearChat() {
        if (conversationService != null) {
            conversationService.clearHistory();
        }
        return ResponseEntity.ok(Map.of("status", "cleared"));
    }

    /**
     * Health check — used by the frontend to verify the backend is reachable
     * before enabling the chat interface.
     */
    @GetMapping(value = "/health", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<HealthResponse> health() {
        return ResponseEntity.ok(
                new HealthResponse("online", "NETRA", "1.0.0")
        );
    }

    /**
     * Interrupts speech synthesis and resets listener to standby.
     */
    @PostMapping("/voice/stop")
    public ResponseEntity<Map<String, String>> stopVoice() {
        if (voiceService != null) {
            voiceService.requestCancel();
            return ResponseEntity.ok(Map.of("status", "stopped", "state", voiceService.getCurrentState()));
        }
        return ResponseEntity.ok(Map.of("status", "noop"));
    }

    /**
     * Puts voice listener into SLEEP mode.
     */
    @PostMapping("/voice/sleep")
    public ResponseEntity<Map<String, String>> sleepVoice() {
        if (voiceService != null) {
            voiceService.requestSleep();
            return ResponseEntity.ok(Map.of("status", "sleeping", "state", voiceService.getCurrentState()));
        }
        return ResponseEntity.ok(Map.of("status", "noop"));
    }

    /**
     * Wakes voice listener from SLEEP mode back to STANDBY.
     */
    @PostMapping("/voice/wake")
    public ResponseEntity<Map<String, String>> wakeVoice() {
        if (voiceService != null) {
            voiceService.requestWakeUp();
            return ResponseEntity.ok(Map.of("status", "awake", "state", voiceService.getCurrentState()));
        }
        return ResponseEntity.ok(Map.of("status", "noop"));
    }

    /**
     * Returns the current voice service state (STANDBY, RECORDING, PROCESSING, SPEAKING, FOLLOW_UP, SLEEPING).
     */
    @GetMapping("/voice/status")
    public ResponseEntity<Map<String, String>> voiceStatus() {
        if (voiceService != null) {
            return ResponseEntity.ok(Map.of("state", voiceService.getCurrentState()));
        }
        return ResponseEntity.ok(Map.of("state", "DISABLED"));
    }
}
