import 'package:flutter/foundation.dart';

enum AssistantBackendMode {
  /// Talks directly to Gemini (and Groq for speech) from the phone — no PC daemon required.
  direct,

  /// Talks to the user's NETRA Spring Boot daemon (desktop or self-hosted server).
  daemon,
}

extension AssistantBackendModeExt on AssistantBackendMode {
  String get storageValue => name;

  String get label =>
      this == AssistantBackendMode.direct ? 'NETRA Cloud' : 'PC Daemon';

  static AssistantBackendMode fromString(String? value) {
    return value == AssistantBackendMode.daemon.name
        ? AssistantBackendMode.daemon
        : AssistantBackendMode.direct;
  }
}

@immutable
class AppSettings {
  final AssistantBackendMode mode;
  final String backendUrl;
  final String geminiApiKey;
  final String geminiModel;
  final String groqApiKey;
  final bool onboarded;

  const AppSettings({
    this.mode = AssistantBackendMode.direct,
    this.backendUrl = '',
    this.geminiApiKey = '',
    this.geminiModel = 'gemini-3.5-flash-lite',
    this.groqApiKey = '',
    this.onboarded = false,
  });

  bool get hasGeminiKey => geminiApiKey.trim().isNotEmpty;
  bool get hasGroqKey => groqApiKey.trim().isNotEmpty;
  bool get hasBackendUrl => backendUrl.trim().isNotEmpty;

  /// Whether the required configuration for the selected mode is present.
  bool get isConfigured => mode == AssistantBackendMode.direct
      ? hasGeminiKey
      : hasBackendUrl;

  AppSettings copyWith({
    AssistantBackendMode? mode,
    String? backendUrl,
    String? geminiApiKey,
    String? geminiModel,
    String? groqApiKey,
    bool? onboarded,
  }) {
    return AppSettings(
      mode: mode ?? this.mode,
      backendUrl: backendUrl ?? this.backendUrl,
      geminiApiKey: geminiApiKey ?? this.geminiApiKey,
      geminiModel: geminiModel ?? this.geminiModel,
      groqApiKey: groqApiKey ?? this.groqApiKey,
      onboarded: onboarded ?? this.onboarded,
    );
  }

  @override
  bool operator ==(Object other) =>
      other is AppSettings &&
      other.mode == mode &&
      other.backendUrl == backendUrl &&
      other.geminiApiKey == geminiApiKey &&
      other.geminiModel == geminiModel &&
      other.groqApiKey == groqApiKey &&
      other.onboarded == onboarded;

  @override
  int get hashCode => Object.hash(
        mode,
        backendUrl,
        geminiApiKey,
        geminiModel,
        groqApiKey,
        onboarded,
      );
}
