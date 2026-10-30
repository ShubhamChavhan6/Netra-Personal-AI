import 'dart:async';
import 'package:flutter_tts/flutter_tts.dart';

class TtsService {
  final FlutterTts _flutterTts = FlutterTts();
  bool _isSpeaking = false;

  void Function()? onStart;
  void Function()? onCompletion;
  void Function(String)? onError;

  TtsService() {
    _initTts();
  }

  Future<void> _initTts() async {
    await _flutterTts.setLanguage('en-US');
    await _flutterTts.setSpeechRate(0.5);
    await _flutterTts.setVolume(1.0);
    await _flutterTts.setPitch(1.0);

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

  bool get isSpeaking => _isSpeaking;

  Future<void> speak(String text) async {
    if (text.trim().isEmpty) return;
    await stop();
    await _flutterTts.speak(text);
  }

  Future<void> stop() async {
    if (_isSpeaking) {
      await _flutterTts.stop();
      _isSpeaking = false;
    }
  }

  Future<void> dispose() async {
    await _flutterTts.stop();
  }
}
