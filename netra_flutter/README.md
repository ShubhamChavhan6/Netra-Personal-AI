# NETRA Flutter Client — Android & Windows

A dual-target Flutter front-end for **Project NETRA**:

- **Android (Play Store target):** full-screen assistant with an animated voice orb, chat transcript, voice input with speech-triggered silence detection, TTS replies, quick prompt chips, settings/onboarding, and error handling.
- **Windows desktop:** borderless floating HUD capsule with global hotkey `Ctrl + Alt + Space`, anchored near the taskbar, connected to the local Spring Boot daemon.

---

## Two ways NETRA works

| Mode | Chat | Voice input (STT) | PC control |
|---|---|---|---|
| **NETRA Cloud** (default on Android) | Direct to Google Gemini using your Gemini API key | Direct to Groq Whisper using your optional Groq API key | Not available (desktop tools require the daemon) |
| **PC Daemon** | To your NETRA Spring Boot server (`/api/chat`) | Uploaded to daemon `/api/transcribe`; falls back to device Groq key if daemon has none and a key is saved | Yes, via the daemon's tools |

Settings and API keys never leave the device except to the services you configure. API keys are stored with `flutter_secure_storage` (Android Keystore-backed) with an app-private `SharedPreferences` fallback; non-secret preferences use `shared_preferences`. On first launch an onboarding screen collects the required configuration and includes a **Test** button for the Gemini key or daemon health check.

---

## Getting started

### Prerequisites

- Flutter 3.50+ (Dart 3.14+)
- Android SDK with platform 36 (for Android builds) / Java 17+ (JDK 24 works)
- Optional: Spring Boot daemon from the repository root (`.\run.bat` or `.\mvnw.cmd spring-boot:run`) for PC Daemon mode

### Install dependencies

```powershell
cd netra_flutter
flutter pub get
```

### Run on Android

```powershell
flutter run -d android
```

- First launch: choose **NETRA Cloud**, paste a free Gemini API key from <https://aistudio.google.com/app/apikey>, optionally add a free Groq key from <https://console.groq.com/keys> for voice, and tap **Start using NETRA**.
- For **PC Daemon** mode: start the daemon on your PC and enter its URL.
  - Android emulator: `http://10.0.2.2:8080`
  - Physical phone on same Wi-Fi: `http://<PC-LAN-IP>:8080` (allow port 8080 through Windows Firewall)
  - Remote: use an HTTPS URL.

### Run on Windows desktop

```powershell
flutter run -d windows
```

- Windows mode automatically connects to the local daemon at `http://127.0.0.1:8080`.
- Press `Ctrl + Alt + Space` anywhere to toggle listening; tray menu offers Activate, Stop Voice, and Exit.

---

## Features and fixes in this version

- **Two backend modes** (`direct` Gemini/Groq and `daemon` Spring Boot) with onboarding and in-app settings sheet.
- **Performance:** 10 Hz microphone amplitude lives in a dedicated Riverpod provider so only the orb rebuilds; the orb is drawn with a lightweight `CustomPainter`/`RepaintBoundary` and gradient glow instead of per-frame blurred `BoxShadow`s; HTTP clients are persistent and reused.
- **Voice VAD fix:** recording only auto-stops after speech is actually detected, waits for speech before starting the silence timer, ignores short noise bursts, enforces a no-speech timeout and max clip length, and deletes temporary files.
- **Reliability:** TTS initialization races fixed with mode callbacks; API errors are shown as friendly SnackBars; stale in-flight replies are ignored via a generation counter; recording/TTS are cancelled when the app backgrounds; chat can be cleared (also clears daemon memory).
- **Security:** keys stored in Android Keystore-backed secure storage; backups disabled in the manifest.
- **Play Store readiness:** complete Android Gradle project, adaptive/legacy icons, splash screen, TTS `<queries>`, R8/proguard config, upload signing config, store graphics, privacy policy, and publishing guide.

---

## Tests and analysis

```powershell
flutter analyze
flutter test
```

Tests cover state transitions, Gemini response parsing/fallback/errors, assistant mode routing and daemon/Groq fallback, settings storage round-trip, and onboarding validation.

---

## Build for Play Store

```powershell
flutter build appbundle --release   # build/app/outputs/bundle/release/app-release.aab
flutter build apk --release         # build/app/outputs/flutter-apk/app-release.apk (for local testing)
```

Release signing reads `android/key.properties` and `android/upload-keystore.jks` (both gitignored). See [`../docs/PLAY_STORE_GUIDE.md`](../docs/PLAY_STORE_GUIDE.md) for the full Play Console checklist, data safety answers, review-key instructions, and store assets.

---

## Project structure

```
netra_flutter/
├── android/                              # Complete Android Gradle project (com.netra.assistant)
├── assets/icons/app_icon.ico             # Windows tray icon
├── store_assets/                         # Play Store icon + feature graphic
├── lib/
│   ├── main.dart                         # App entry, services orchestration, lifecycle, desktop setup
│   ├── core/
│   │   ├── constants.dart                # Endpoints, models, dimensions, palette
│   │   ├── models/app_settings.dart      # AppSettings + AssistantBackendMode
│   │   └── state/netra_state.dart        # Riverpod state + split amplitude provider
│   ├── services/
│   │   ├── api_service.dart              # Daemon REST + /api/transcribe multipart client
│   │   ├── gemini_service.dart           # Direct Gemini generateContent REST client
│   │   ├── groq_service.dart             # Direct Groq Whisper STT client
│   │   ├── assistant_service.dart        # Mode routing, history, STT fallback
│   │   ├── audio_service.dart            # 16kHz mono WAV recorder with robust VAD
│   │   ├── tts_service.dart              # TTS wrapper with mode callbacks
│   │   └── settings_store.dart           # SharedPreferences + secure storage
│   └── ui/
│       ├── onboarding/onboarding_screen.dart
│       ├── settings/settings_editor.dart, settings_sheet.dart
│       ├── mobile/mobile_assistant_screen.dart
│       ├── windows/floating_capsule_window.dart
│       └── widgets/glowing_orb.dart, chat_bubbles.dart
└── test/                                 # Unit + widget tests
```

---

## Troubleshooting

- **Microphone permission denied:** enable it in Android Settings → Apps → NETRA → Permissions, then tap the orb again.
- **"Invalid Gemini API key":** re-check the key in Settings or create a new one in Google AI Studio.
- **Voice needs a Groq key (Cloud mode):** add one in Settings; typing still works without it.
- **Daemon offline:** confirm the daemon is running, the URL uses the right scheme/port, both devices are on the same network, and Windows Firewall allows port 8080.
- **TTS silent:** ensure a system Text-to-Speech engine and English voice data are installed/enabled in Android settings.
