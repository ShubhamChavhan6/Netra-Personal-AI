# Project NETRA (नेत्र) — Personal AI Assistant

> **Personal AI assistant** powered by **Google Gemini**, **Groq Whisper**, **Vosk** wake-word detection, and **LangChain4j**, built on **Java 21 + Spring Boot 3.3**, with an **Android + Windows Flutter client**.

NETRA works in two modes:

- **NETRA Cloud (Android default):** the phone chats directly with Gemini using your own API key and uses Groq directly for voice input — no PC required.
- **PC Daemon:** the Flutter app connects to the Spring Boot daemon on your PC for desktop control, local voice loop, screen vision, and system tools. Mobile voice uploads can use the daemon's Groq key via `POST /api/transcribe`.

---

## 📱 Android app (Play Store)

The Flutter client lives in [`netra_flutter/`](netra_flutter/). It includes onboarding/settings, secure key storage, optimized voice orb, robust VAD, TTS replies, error handling, and a complete signed-release-ready Android project (`com.netra.assistant`, target SDK 36).

```powershell
cd netra_flutter
flutter pub get
flutter run -d android
# Release builds:
flutter build appbundle --release
flutter build apk --release
```

- Client documentation: [`netra_flutter/README.md`](netra_flutter/README.md)
- **Play Store publishing guide:** [`docs/PLAY_STORE_GUIDE.md`](docs/PLAY_STORE_GUIDE.md)
- **Privacy policy:** [`PRIVACY_POLICY.md`](PRIVACY_POLICY.md)
- Store graphics: `netra_flutter/store_assets/`

---

## ✨ Backend architecture

```
[TargetDataLine Microphone] (optional: NETRA_VOICE_ENABLED=false on headless servers)
           │ (16kHz 16-bit PCM)
           ▼
[Vosk Wake-Word Engine]       ──► "Netra" wake word
           │
           ▼
   [Chime Emitter]            ──► Dual-frequency wake chime
           │
 [VAD Speech Recorder]        ──► Records until silence
           │
 [Groq Whisper STT API]       ──► Fast speech-to-text
           │
 [PersonalAgent / Gemini]     ──► LangChain4j AI orchestration + tools
    ├── DesktopActionTool     ──► Open/control desktop apps, web, windows
    ├── MediaAndSystemTool    ──► Media & system actions
    ├── ScreenVisionTool      ──► Screenshot + Gemini Vision analysis
    └── WebSearchTool         ──► Tavily AI Search + DuckDuckGo fallback
           │
 [Speaker Audio Playback]     ──► Windows TTS speech output (optional)
           │
[Follow-Up Window]            ──► Continue conversation without wake word
           │
           ▼
[Standby Keyword Mode]
```

### API endpoints

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/health` | Health check (`{"status":"online","agent":"NETRA","version":"1.0.0"}`) |
| `POST` | `/api/chat` | Chat with the daemon (`{"message": "..."}` → `{"reply": "..."}`) |
| `POST` | `/api/chat/clear` | Clear daemon conversation memory |
| `POST` | `/api/transcribe` | Multipart (`file`) audio upload → `{"text": "..."}` for the mobile app |
| `POST` | `/api/voice/stop` / `sleep` / `wake` | Control the PC voice loop |
| `GET` | `/api/voice/status` | Get voice loop status |

`/api/transcribe` returns `400` for an empty upload, `503` when the daemon has no Groq key configured, `422` when the transcript is empty, and `500` on transcription failure.

---

## ⚙️ Configuration

Create a `.env` file in the project root (gitignored) or set environment variables:

```properties
GEMINI_API_KEY=your_gemini_api_key
GROQ_API_KEY=your_groq_key

# Optional
TAVILY_API_KEY=
NETRA_VOICE_ENABLED=true    # set false on headless/remote servers to disable PC mic loop
NETRA_TTS_ENABLED=true      # set false to disable PC speaker TTS
```

Key settings in `src/main/resources/application.properties`:

- `netra.gemini.model-name=gemini-3.5-flash-lite`, fallback `gemini-flash-latest`
- `netra.groq.model=whisper-large-v3-turbo`
- `netra.vosk.model-path=models/vosk-model-small-en-us-0.15`
- `spring.servlet.multipart.max-file-size=25MB` for mobile audio uploads
- `server.compression.enabled=true` for faster mobile responses

---

## 🚀 Running the backend

```powershell
# Set keys in .env or in the shell, then:
.\run.bat
# or
.\mvnw.cmd spring-boot:run
```

Open <http://localhost:8080> for the web dashboard.

### Running tests

```powershell
.\mvnw.cmd test
```

Test reports are written to `target/surefire-reports/`.

---

## 🔐 Security notes

- `.env`, `netra_flutter/android/key.properties`, and `*.jks` keystores are gitignored — never commit them.
- Android API keys are stored in Keystore-backed secure storage; Android backups are disabled for the app.
- For remote daemon access, put the backend behind HTTPS. Local LAN `http://` works for testing because the Android manifest allows cleartext traffic.
