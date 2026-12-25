import '../core/models/app_settings.dart';
import '../core/state/netra_state.dart';
import 'api_service.dart';
import 'gemini_service.dart';
import 'groq_service.dart';

class AssistantException implements Exception {
  final String message;
  AssistantException(this.message);

  @override
  String toString() => message;
}

/// Routes chat and voice requests to either the on-device/cloud Gemini mode
/// or the user's NETRA Spring Boot daemon.
class AssistantService {
  final ApiService api;
  final GeminiService gemini;
  final GroqService groq;

  AppSettings _settings;
  final List<ChatMessage> _history = [];

  AssistantService({
    required AppSettings settings,
    ApiService? api,
    GeminiService? gemini,
    GroqService? groq,
  })  : _settings = settings,
        api = api ?? ApiService(),
        gemini = gemini ?? GeminiService(),
        groq = groq ?? GroqService() {
    if (settings.backendUrl.trim().isNotEmpty) {
      this.api.setBaseUrl(settings.backendUrl);
    }
  }

  AppSettings get settings => _settings;

  void updateSettings(AppSettings settings) {
    final modeChanged = settings.mode != _settings.mode;
    _settings = settings;
    if (settings.backendUrl.trim().isNotEmpty) {
      api.setBaseUrl(settings.backendUrl);
    }
    if (modeChanged) {
      _history.clear();
    }
  }

  /// Checks whether the configured backend is reachable.
  Future<bool> checkHealth() async {
    if (_settings.mode == AssistantBackendMode.direct) {
      return _settings.hasGeminiKey;
    }
    return api.checkHealth();
  }

  Future<String> sendMessage(String message) async {
    if (_settings.mode == AssistantBackendMode.direct) {
      if (!_settings.hasGeminiKey) {
        return 'NETRA is ready in offline mode. To enable AI chat, open Settings to add a Gemini API key or connect to a configured NETRA backend.';
      }
      final reply = await gemini.sendMessage(
        apiKey: _settings.geminiApiKey,
        model: _settings.geminiModel,
        history: _history,
        message: message,
      );
      _history.add(ChatMessage(text: message, isUser: true));
      _history.add(ChatMessage(text: reply, isUser: false));
      if (_history.length > 24) {
        _history.removeRange(0, _history.length - 24);
      }
      return reply;
    }
    return api.sendChatMessage(message);
  }

  /// Transcribes a recorded audio clip.
  ///
  /// In Daemon mode the clip is uploaded to the daemon first (keys stay off the
  /// phone). If the daemon lacks a Groq key / endpoint and the user supplied a
  /// local Groq key, it falls back to direct Groq transcription.
  Future<String> transcribeAudio(String audioFilePath) async {
    if (_settings.mode == AssistantBackendMode.daemon) {
      try {
        return await api.transcribeAudioFile(audioFilePath);
      } on ApiException catch (e) {
        final canFallback = _settings.hasGroqKey &&
            (e.statusCode == 404 ||
                e.statusCode == 503 ||
                e.statusCode == 501 ||
                e.statusCode == 400);
        if (!canFallback) {
          if (e.statusCode == 503 && !_settings.hasGroqKey) {
            throw AssistantException(
              'Voice input is not configured on the server. Add a Groq API key in Settings, or set GROQ_API_KEY on the daemon.',
            );
          }
          rethrow;
        }
      }
    }

    if (!_settings.hasGroqKey) {
      throw AssistantException(
        'Voice input needs a Groq API key. Open Settings and add one to use the microphone.',
      );
    }
    return groq.transcribeAudioFile(
      audioFilePath,
      apiKey: _settings.groqApiKey,
    );
  }

  Future<void> clearHistory() async {
    _history.clear();
    if (_settings.mode == AssistantBackendMode.daemon) {
      await api.clearChat();
    }
  }

  void dispose() {
    api.dispose();
    gemini.dispose();
    groq.dispose();
  }
}
