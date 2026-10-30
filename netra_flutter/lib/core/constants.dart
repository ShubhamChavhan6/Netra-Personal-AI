import 'package:flutter/material.dart';

class NetraConstants {
  // Spring Boot Daemon Endpoints
  // Default for Windows desktop is localhost:8080.
  // For Android emulator, use 10.0.2.2:8080. For physical phone, use PC LAN IP (e.g. 192.168.1.x:8080).
  static const String defaultBackendUrl = 'http://127.0.0.1:8080';
  static const String androidEmulatorBackendUrl = 'http://10.0.2.2:8080';

  // Groq API Endpoint for Direct Device STT (Optional fallback if backend STT is not used)
  static const String groqWhisperUrl = 'https://api.groq.com/openai/v1/audio/transcriptions';

  // Windows HUD Window Dimensions
  static const double capsuleWidth = 260.0;
  static const double capsuleHeight = 64.0;
  static const double capsuleMarginOffset = 24.0;

  // Colors & Aesthetic Palette (Obsidian Dark with Neon Cyan/Violet Accents)
  static const Color backgroundObsidian = Color(0xFF0D0F14);
  static const Color surfaceCard = Color(0xFF161922);
  static const Color surfaceCardBorder = Color(0xFF262C3D);

  static const Color accentCyan = Color(0xFF00E5FF);
  static const Color accentIndigo = Color(0xFF7C4DFF);
  static const Color accentGreen = Color(0xFF00E676);
  static const Color accentAmber = Color(0xFFFFB300);
  static const Color accentRed = Color(0xFFFF5252);

  // State Color Palette
  static const Color colorIdle = Color(0xFF5A6275);
  static const Color colorListening = Color(0xFF00E5FF);
  static const Color colorThinking = Color(0xFFFFB300);
  static const Color colorSpeaking = Color(0xFF00E676);
}
