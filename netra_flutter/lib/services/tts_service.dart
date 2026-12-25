import 'dart:async';

import 'package:flutter_tts/flutter_tts.dart';

class TtsService {
  final FlutterTts _flutterTts = FlutterTts();
  late final Future<void> _initFuture;
  bool _isSpeaking = false;

  void Function()? onStart;
  void Function()? onCompletion;
  void Function(String)? onError;

  TtsService() {
    _configureHandlers();
    _initFuture = _initTts();
  }

  void _configureHandlers() {
    _flutterTts.setStartHandler(() {
      _isSpeaking = true;
      onStart?.call();
    });
    _flutterTts.setCompletionHandler(() {
      _isSpeaking = false;
      onCompletion?.call();
    });
    _flutterTts.setCancelHandler(() {
      _isSpeaking = false;
      onCompletion?.call();
    });
    _flutterTts.setErrorHandler((msg) {
      _isSpeaking = false;
      onError?.call(msg.toString());
    });
  }

  Future<void> _initTts() async {
    try {
      await _flutterTts.setLanguage('en-US');
      await _flutterTts.setSpeechRate(0.5);
      await _flutterTts.setVolume(1.0);
      await _flutterTts.setPitch(1.0);
    } catch (_) {
      // TTS may be unavailable on some devices; errors surface when speaking.
    }
  }

  bool get isSpeaking => _isSpeaking;

  Future<void> speak(String text) async {
    final clean = _cleanForSpeech(text);
    if (clean.isEmpty) return;
    await _initFuture;
    await stop();
    if (_isSpeaking) return;
    _isSpeaking = true;
    onStart?.call();
    try {
      await _flutterTts.speak(clean);
    } catch (e) {
      _isSpeaking = false;
      onError?.call(e.toString());
    }
  }

  Future<void> stop() async {
    try {
      await _flutterTts.stop();
    } catch (_) {}
    if (_isSpeaking) {
      _isSpeaking = false;
      onCompletion?.call();
    }
  }

  String _cleanForSpeech(String text) {
    return text
        .replaceAll(RegExp(r'```[\s\S]*?```'), ' Code snippet. ')
        .replaceAll(RegExp(r'`([^`]+)`'), r'$1')
        .replaceAll(RegExp(r'https?://\S+'), '')
        .replaceAll(RegExp(r'#{1,6}\s*'), '')
        .replaceAll(RegExp(r'[*_~]'), '')
        .replaceAll(RegExp(r'\s+'), ' ')
        .trim();
  }

  Future<void> dispose() async {
    try {
      await _flutterTts.stop();
    } catch (_) {}
    _isSpeaking = false;
  }
}
