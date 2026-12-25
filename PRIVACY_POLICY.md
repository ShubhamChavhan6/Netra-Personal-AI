# NETRA Privacy Policy

**Last updated: December 18, 2026**

NETRA ("NETRA", "the App", "we", "us") is a personal AI assistant application for Android and Windows. This Privacy Policy explains what information the App processes, how it is used, and the choices you have.

NETRA is designed to be **private by default**. The developer does not operate a central account system, analytics service, advertising network, or server that stores your conversations.

---

## 1. Two ways NETRA works

NETRA lets you choose how it connects:

1. **NETRA Cloud mode (direct)** — The App talks directly from your device to Google's Gemini API for chat and, if you speak, to Groq's Whisper API for speech-to-text. You provide your own API keys.
2. **PC Daemon mode** — The App talks to a NETRA backend server that you run on your own PC or hosting provider. That server may call Gemini and Groq using the server operator's own API keys.

In both modes, requests go to the destination you selected. The developer of NETRA does not receive or store your messages, voice recordings, or API keys.

---

## 2. Information the App processes

### API keys and settings
- Your Gemini API key, optional Groq API key, selected mode, Gemini model name, and daemon URL are stored **only on your device**.
- API keys are stored using Android Keystore-backed secure storage (`flutter_secure_storage`). If secure storage is unavailable, the App falls back to app-private storage.
- If you choose PC Daemon mode, your Groq API key is optional and is only used if the daemon cannot transcribe audio itself.
- API keys are sent only to the service they belong to (Google Gemini or Groq) or to the daemon URL you configure. They are never sent to the developer.

### Chat messages and prompts
- **NETRA Cloud mode:** the messages you type, your recent conversation history (up to 16 recent turns), and a system instruction are sent to the Gemini API using your API key.
- **PC Daemon mode:** your message is sent to the NETRA daemon URL you configured.
- Conversation history is kept in memory on your device while the App is running. Tapping **Clear chat** removes it, and closing the App also clears it. It is not stored on a developer server.

### Voice recordings
- The microphone is used only when you tap the orb / microphone button and grant the Android microphone permission.
- Audio is recorded to a temporary file on your device and sent for transcription:
  - **NETRA Cloud mode:** directly to the Groq Whisper API using your Groq API key.
  - **PC Daemon mode:** to your configured daemon at `/api/transcribe`, which forwards it to Groq using the daemon operator's key. If the daemon is not configured for speech-to-text and you supplied a local Groq key, the App falls back to sending the audio to Groq directly.
- Temporary audio files are deleted from the App's temporary storage after processing or cancellation.
- Audio is not stored by the developer.

### Device and usage data
- The App does **not** include advertising SDKs, analytics SDKs, crash-reporting SDKs, or tracking.
- The App does not collect your contacts, location, photos, files, or device identifiers.
- Google Play and the operating system may collect crash diagnostics or installation information according to your device settings and Google's own policies; the developer does not receive additional analytics from the App.

---

## 3. Third-party services

Depending on the mode you choose, your data may be processed by:

- **Google Gemini API** (Google AI Studio / Google LLC) — chat and reasoning.
  - Terms: https://ai.google.dev/gemini-api/terms
  - Privacy: https://policies.google.com/privacy
- **Groq Whisper API** (Groq, Inc.) — speech-to-text.
  - Terms: https://groq.com/terms-of-service/
  - Privacy: https://groq.com/privacy-policy/
- **Your self-hosted NETRA daemon** — if you use PC Daemon mode, the operator of that server controls its data handling. If you run the daemon yourself, you control it.

These providers process data under their own terms and privacy policies. Free-tier API usage may be used by those providers to improve their services; review their terms before sending sensitive information.

---

## 4. Permissions used by the App

| Permission | Why it is used |
|---|---|
| `RECORD_AUDIO` | Records your voice only after you tap the voice orb or microphone button. |
| `INTERNET` | Sends chat messages, voice recordings, and connection checks to Gemini, Groq, or your configured daemon. |
| `ACCESS_NETWORK_STATE` | Supports reliable network handling and connection status. |
| `VIBRATE` | Provides light haptic feedback on buttons and the voice orb. |

The App does not request microphone permission at launch; Android asks when you first start voice input.

---

## 5. Data security and retention

- API keys on Android are protected with Keystore-backed secure storage.
- Requests to Gemini and Groq use HTTPS.
- If you configure a daemon URL using `http://` (for example, a PC on your local network), traffic to that daemon is not encrypted. Use a trusted local network or an HTTPS endpoint for remote servers.
- Chat history lives only in memory on the device.
- Temporary audio clips are deleted after use.
- Settings and API keys remain on your device until you clear the App's data or uninstall the App.

---

## 6. Your choices and data deletion

- **Remove stored settings and keys:** Go to Android **Settings → Apps → NETRA → Storage → Clear data**, or uninstall the App.
- **Revoke API keys:** Delete or rotate your API keys in Google AI Studio and the Groq Console at any time.
- **Clear conversation history:** Use the clear-chat button in the App or close the App.
- **Delete a self-hosted daemon's data:** Follow the retention practices of the daemon operator (if you run it, review your own logs and conversation storage).

---

## 7. Children's privacy

NETRA is not directed to children under 13 (or the minimum age required in your country). Do not use the App if you are below that age. We do not knowingly collect personal information from children.

---

## 8. International processing

Google, Groq, or your daemon host may process data in countries other than your own. Their processing is governed by their respective privacy policies and your agreements with them.

---

## 9. Changes to this Privacy Policy

We may update this policy when the App's features or legal requirements change. The "Last updated" date at the top will change when we do. Continued use of the App after an update means you accept the revised policy.

---

## 10. Contact

If you have questions about this Privacy Policy or the App, contact:

**Email:** `<your-support-email@example.com>` <!-- Replace with your real support email before publishing on Google Play -->

You can also open an issue on the project repository.
