# NETRA Flutter Client — Dual-Target (Windows & Android)

A dual-target Flutter front-end for **Project NETRA**, providing:
- **On Windows**: A borderless, translucent, floating status capsule HUD with global hotkey support (`Ctrl + Alt + Space`), anchored above the taskbar.
- **On Android**: A full-screen Material 3 assistant with an interactive animated glowing voice orb, tactile haptic feedback, quick prompt chips, and a scrolling conversation transcript.

---

## 🏗️ Architecture

```
[ User Interaction ] ───▶ [ Audio Pipeline ] ───▶ [ Groq STT ] ───▶ [ Spring Boot Daemon ] ───▶ [ Native TTS ]
(Tap on Android /          (record package +       (Whisper v3      (LangChain4j + Gemini         (flutter_tts
 Hotkey on Windows)         RMS VAD buffer)         over HTTPS)      Tools & Orchestration)        Playback)
                                    │
                                    ▼
                         [ Dynamic UI State Engine ]
                         (Idle ➔ Listening ➔ Thinking ➔ Speaking)
```

---

## 🚀 Getting Started

### 1. Prerequisites
- **Flutter SDK** (3.x or higher)
- **Java 21 + Spring Boot Daemon** running in the root directory:
  ```powershell
  # In root Netra-personal-ai directory
  .\run.bat
  # OR
  mvn spring-boot:run
  ```

### 2. Configure Backend Connection
- **Windows Desktop**: Automatically connects to `http://127.0.0.1:8080`.
- **Android Emulator**: Uses `http://10.0.2.2:8080` (pre-configured).
- **Physical Android Phone**: Tap the ⚙️ Settings icon in the top right and enter your host PC's Wi-Fi IP (e.g. `http://192.168.1.15:8080`).

### 3. Run on Windows Desktop
```powershell
cd netra_flutter
flutter pub get
flutter run -d windows
```
- **Summon NETRA**: Press `Ctrl + Alt + Space` anywhere in Windows to trigger listening.
- **Cancel / Stop**: Click the Cancel button or trigger hotkey again.

### 4. Run on Android Mobile
```powershell
cd netra_flutter
flutter pub get
flutter run -d android
```
- **Summon NETRA**: Tap the animated Glowing Orb or tap the microphone button.

---

## 📦 Project Structure

```
netra_flutter/
├── android/app/src/main/AndroidManifest.xml  # Permissions (RECORD_AUDIO, INTERNET, VIBRATE)
├── lib/
│   ├── main.dart                             # App entry, Windows shell setup & lifecycle
│   ├── core/
│   │   ├── constants.dart                    # Endpoints, dimensions & color palette
│   │   └── state/netra_state.dart            # Riverpod StateNotifier state machine
│   ├── services/
│   │   ├── api_service.dart                  # REST client for Spring Boot daemon
│   │   ├── audio_service.dart                # Mic capture & silence detection
│   │   ├── groq_service.dart                 # Direct Groq Whisper STT multipart client
│   │   └── tts_service.dart                  # Native voice synthesis
│   └── ui/
│       ├── widgets/
│       │   ├── glowing_orb.dart              # Multi-state glowing breathing voice orb
│       │   └── chat_bubbles.dart             # Message bubble transcript
│       ├── windows/
│       │   └── floating_capsule_window.dart  # Windows floating HUD capsule
│       └── mobile/
│           └── mobile_assistant_screen.dart  # Android Material 3 interface
└── pubspec.yaml                              # Flutter dependencies
```
