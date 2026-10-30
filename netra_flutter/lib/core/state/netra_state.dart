import 'package:flutter/foundation.dart';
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

class NetraState {
  final AssistantMode mode;
  final List<ChatMessage> messages;
  final String currentTranscript;
  final String? lastError;
  final bool isConnected;
  final double audioAmplitude; // 0.0 to 1.0 for audio wave / orb pulse

  const NetraState({
    this.mode = AssistantMode.idle,
    this.messages = const [],
    this.currentTranscript = '',
    this.lastError,
    this.isConnected = false,
    this.audioAmplitude = 0.0,
  });

  NetraState copyWith({
    AssistantMode? mode,
    List<ChatMessage>? messages,
    String? currentTranscript,
    String? lastError,
    bool? isConnected,
    double? audioAmplitude,
  }) {
    return NetraState(
      mode: mode ?? this.mode,
      messages: messages ?? this.messages,
      currentTranscript: currentTranscript ?? this.currentTranscript,
      lastError: lastError,
      isConnected: isConnected ?? this.isConnected,
      audioAmplitude: audioAmplitude ?? this.audioAmplitude,
    );
  }
}

class NetraStateNotifier extends StateNotifier<NetraState> {
  NetraStateNotifier() : super(const NetraState());

  void setMode(AssistantMode mode) {
    state = state.copyWith(mode: mode);
  }

  void setConnected(bool connected) {
    state = state.copyWith(isConnected: connected);
  }

  void setAudioAmplitude(double amp) {
    state = state.copyWith(audioAmplitude: amp.clamp(0.0, 1.0));
  }

  void setCurrentTranscript(String transcript) {
    state = state.copyWith(currentTranscript: transcript);
  }

  void addMessage(String text, {required bool isUser}) {
    final updated = List<ChatMessage>.from(state.messages)
      ..add(ChatMessage(text: text, isUser: isUser));
    state = state.copyWith(messages: updated, currentTranscript: '');
  }

  void setError(String? error) {
    state = state.copyWith(lastError: error, mode: AssistantMode.idle);
  }

  void clearError() {
    state = state.copyWith(lastError: null);
  }
}

final netraStateProvider =
    StateNotifierProvider<NetraStateNotifier, NetraState>((ref) {
  return NetraStateNotifier();
});
