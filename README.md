# Project NETRA (नेत्र) — Personal AI Assistant

> **Autonomous personal AI assistant** powered by **Google Gemini 1.5 Flash**, **Porcupine wake-word engine**, **Groq Whisper**, and **LangChain4j**, built on **Java 21 + Spring Boot 3.3**.

---

## ✨ System Architecture

NETRA runs an always-listening, event-driven voice and multimodal assistant lifecycle:

```
[TargetDataLine Microphone]
           │ (16kHz 16-bit PCM on Java 21 Virtual Thread)
           ▼
[Porcupine Wake-Word Engine]  ──► Keyword: "Netra" (or JARVIS fallback)
           │
           ▼ (Triggered)
   [Chime Emitter]            ──► Dual-frequency wake chime
           │
 [VAD Speech Recorder]        ──► Records until 1.5s silence (RMS-based)
           │
 [Groq Whisper STT API]       ──► Fast speech-to-text (whisper-large-v3)
           │
 [PersonalAgent / Gemini]     ──► LangChain4j AI orchestration + tools
    ├── ScreenVisionTool      ──► java.awt.Robot screenshot + Gemini Vision
    ├── SystemTools           ──► Local file search, desktop app launching, URL opening
    └── WebSearchTool         ──► Tavily AI Search + DuckDuckGo fallback
           │
 [Speaker Audio Playback]     ──► Native Windows TTS speech output
           │
[5-Second Follow-Up Window]   ──► Keeps mic open; continue conversation without wake-word
           │ (5s silence)
           ▼
[Standby Keyword Mode]
```

---

## ⚡ Features & Capabilities

| Feature | Mechanism |
|---|---|
| 🎙 **Wake-Word Engine** | Local wake-word detection via `ai.picovoice:porcupine-java` (version 3.0.2) running on a Java 21 Virtual Thread. |
| 🔔 **Subtle Wake Chime** | Dual-tone sine wave chime synthesized in RAM with zero disk I/O. |
| 🤫 **RMS-Based VAD** | Voice Activity Detection stops recording after **1.5 seconds of consecutive silence**. |
| ⚡ **Groq Whisper STT** | Streams WAV audio buffer via Java 21 `HttpClient` multipart request to `whisper-large-v3`. |
| 👁 **Screen Vision** | Full screen capture via `java.awt.Robot` with multimodal Gemini Vision analysis. |
| 📂 **System Tools** | Native file finder (restricted to user home directory) and desktop application launcher (`SystemTools`). |
| 🌐 **Web Search** | Live web searching via **Tavily AI Search** with automatic **DuckDuckGo** fallback. |
| 🔊 **Audio Playback** | Natural text-to-speech synthesized through laptop speakers with instant interruption on stop commands. |
| 🔁 **5s Follow-Up Window** | Keeps microphone listening for 5 seconds after speaking so you can follow up without repeating "Netra". |
| 🛑 **Voice Control Commands** | Direct voice control for immediate stop, sleep mode, wake up, and shutdown. |

### 🗣️ Voice Commands Quick Reference

| Intent | Voice Command | Behavior |
|---|---|---|
| **Start / Wake Up** | `"Hey Netra"` or `"Netra"` | Plays chime, wakes assistant, and starts recording your request. |
| **Stop / Cancel** | `"Stop"`, `"Cancel"`, `"Never mind"`, `"Dismiss"` | Immediately aborts active speech and queries; plays dismiss tone and returns to standby. |
| **Go to Sleep** | `"Go to sleep"`, `"Stop listening"`, `"Mute"` | Enters low-power `SLEEPING` mode. Mic ignores casual chatter. |
| **Wake from Sleep** | `"Wake up"`, `"Wake up Netra"`, `"Hey Netra"` | Awakens from sleep mode and enters active listening window. |
| **Shut Down** | `"Shut down"`, `"Exit"`, `"Quit Netra"` | Bids farewell and safely terminates the application. |

---

## ⚙️ Configuration (`src/main/resources/application.properties`)

```properties
# ── Gemini API (Reasoning & Screen Vision) ────────────────────
netra.gemini.api-key=${GEMINI_API_KEY:YOUR_GEMINI_API_KEY_HERE}
netra.gemini.model-name=gemini-1.5-flash
netra.memory.window-size=15

# ── Picovoice Porcupine (Wake-Word Engine) ────────────────────
# Get a free key at https://console.picovoice.ai/
netra.porcupine.access-key=${PICOVOICE_ACCESS_KEY:YOUR_PICOVOICE_ACCESS_KEY_HERE}
netra.porcupine.keyword-path=${NETRA_KEYWORD_PATH:}
netra.porcupine.sensitivity=0.5

# ── Groq Whisper (Speech-To-Text / VAD) ───────────────────────
# Get a free key at https://console.groq.com/keys
netra.groq.api-key=${GROQ_API_KEY:YOUR_GROQ_API_KEY_HERE}
netra.groq.model=whisper-large-v3

# ── VAD & Follow-Up Window ───────────────────────────────────
netra.vad.silence-threshold=600.0
netra.vad.silence-duration-ms=1500
netra.follow-up.window-ms=5000

# ── Audio Playback (Speaker TTS) ──────────────────────────────
netra.tts.enabled=true

# ── Web Search ────────────────────────────────────────────────
netra.tavily.api-key=${TAVILY_API_KEY:}
```

---

## 🚀 Running NETRA

```powershell
# Set API keys
$env:GEMINI_API_KEY = "your_gemini_key"
$env:PICOVOICE_ACCESS_KEY = "your_picovoice_key" # optional: enables wake word
$env:GROQ_API_KEY = "your_groq_key"             # optional: enables whisper STT

# Launch with Maven or run.bat
.\run.bat
```

Open **[http://localhost:8080](http://localhost:8080)** to access the visual glassmorphic dashboard while NETRA listens for your voice commands in the background!
