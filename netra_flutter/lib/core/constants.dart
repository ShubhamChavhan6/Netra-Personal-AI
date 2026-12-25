import 'package:material_ui/material_ui.dart';

class NetraConstants {
  // Spring Boot Daemon Endpoints
  // Optional build-time override: --dart-define=NETRA_BACKEND_URL=https://your-proxy.example.com
  static const String envBackendUrl =
      String.fromEnvironment('NETRA_BACKEND_URL', defaultValue: '');
  // Default for Windows desktop is localhost:8080.
  // For Android emulator, use 10.0.2.2:8080. For physical phone, use PC LAN IP (e.g. 192.168.1.x:8080).
  static const String defaultBackendUrl = 'http://127.0.0.1:8080';
  static const String androidEmulatorBackendUrl = 'http://10.0.2.2:8080';

  // Groq API Endpoint for Direct Device STT
  static const String groqWhisperUrl =
      'https://api.groq.com/openai/v1/audio/transcriptions';
  static const String defaultGroqModel = 'whisper-large-v3-turbo';

  // Gemini API for Standalone (no PC daemon required) chat mode
  static const String geminiBaseUrl =
      'https://generativelanguage.googleapis.com/v1beta';
  static const String defaultGeminiModel = 'gemini-3.5-flash-lite';
  static const String fallbackGeminiModel = 'gemini-flash-latest';

  // Windows HUD Window Dimensions
  static const double capsuleWidth = 260.0;
  static const double capsuleHeight = 64.0;
  static const double capsuleMarginOffset = 24.0;

  // Colors & Aesthetic Palette (Slate-Indigo Glass with Electric Cyan/Violet Accents)
  static const Color backgroundObsidian = Color(0xFF090C18);
  static const Color surfaceCard = Color(0xFF121728);
  static const Color surfaceCardBorder = Color(0xFF25304A);

  static const Color accentCyan = Color(0xFF22D3EE);
  static const Color accentIndigo = Color(0xFFA78BFA);
  static const Color accentGreen = Color(0xFF34D399);
  static const Color accentAmber = Color(0xFFFBBF24);
  static const Color accentRed = Color(0xFFF87171);
}

