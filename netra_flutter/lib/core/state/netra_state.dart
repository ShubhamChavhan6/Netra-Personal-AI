import 'package:flutter_riverpod/flutter_riverpod.dart';

enum AssistantMode {
  idle,
  listening,
  thinking,
  speaking,
}

extension AssistantModeExt on AssistantMode {
  String get label {
    switch (this) {
      case AssistantMode.idle:
        return 'Standby';
      case AssistantMode.listening:
        return 'Listening...';
      case AssistantMode.thinking:
        return 'Thinking...';
      case AssistantMode.speaking:
        return 'Speaking...';
    }
  }
}

class ChatMessage {
  final String text;
  final bool isUser;
  final DateTime timestamp;

  ChatMessage({
    required this.text,
    required this.isUser,
    DateTime? timestamp,
  }) : timestamp = timestamp ?? DateTime.now();
}

const Object _unset = Object();

class NetraState {
  final AssistantMode mode;
  final List<ChatMessage> messages;
  final String currentTranscript;
  final String? lastError;
  final bool isConnected;

  const NetraState({
    this.mode = AssistantMode.idle,
    this.messages = const [],
    this.currentTranscript = '',
    this.lastError,
    this.isConnected = false,
  });

  NetraState copyWith({
    AssistantMode? mode,
    List<ChatMessage>? messages,
    String? currentTranscript,
    Object? lastError = _unset,
    bool? isConnected,
  }) {
    return NetraState(
      mode: mode ?? this.mode,
      messages: messages ?? this.messages,
      currentTranscript: currentTranscript ?? this.currentTranscript,
      lastError:
          identical(lastError, _unset) ? this.lastError : lastError as String?,
      isConnected: isConnected ?? this.isConnected,
    );
  }
}

class NetraStateNotifier extends Notifier<NetraState> {
  @override
  NetraState build() => const NetraState();

  void setMode(AssistantMode mode) {
    if (state.mode == mode) return;
    state = state.copyWith(mode: mode);
  }

  void setConnected(bool connected) {
    if (state.isConnected == connected) return;
    state = state.copyWith(isConnected: connected);
  }

  void setCurrentTranscript(String transcript) {
    if (state.currentTranscript == transcript) return;
    state = state.copyWith(currentTranscript: transcript);
  }

  void addMessage(String text, {required bool isUser}) {
    final updated = List<ChatMessage>.from(state.messages)
      ..add(ChatMessage(text: text, isUser: isUser));
    state = state.copyWith(messages: updated, currentTranscript: '');
  }

  void clearMessages() {
    state = state.copyWith(messages: const [], currentTranscript: '');
  }

  void setError(String? error) {
    state = state.copyWith(lastError: error, mode: AssistantMode.idle);
  }

  void clearError() {
    if (state.lastError == null) return;
    state = state.copyWith(lastError: null);
  }
}

final netraStateProvider =
    NotifierProvider<NetraStateNotifier, NetraState>(NetraStateNotifier.new);

/// High-frequency microphone amplitude kept separate so 10Hz amplitude updates
/// only rebuild the glowing orb instead of the whole screen.
class AudioAmplitudeNotifier extends Notifier<double> {
  @override
  double build() => 0.0;

  void setAmplitude(double value) {
    final clamped = value.clamp(0.0, 1.0).toDouble();
    if ((state - clamped).abs() < 0.01) return;
    state = clamped;
  }
}

final audioAmplitudeProvider =
    NotifierProvider<AudioAmplitudeNotifier, double>(
        AudioAmplitudeNotifier.new);
