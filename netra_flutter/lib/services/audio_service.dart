import 'dart:async';
import 'dart:io';

import 'package:path_provider/path_provider.dart';
import 'package:record/record.dart';

class AudioPermissionException implements Exception {
  final String message;
  AudioPermissionException(this.message);

  @override
  String toString() => message;
}

/// Records 16kHz mono WAV audio with speech-triggered silence detection.
///
/// Unlike the original implementation, recording only auto-stops after speech
/// has actually been detected, so a short pause before speaking never cuts the
/// recording off prematurely. Also enforces a no-speech timeout and max length.
class AudioService {
  final AudioRecorder _recorder = AudioRecorder();
  StreamSubscription<Amplitude>? _amplitudeSubscription;
  Timer? _silenceTimer;
  Timer? _noSpeechTimer;
  Timer? _maxDurationTimer;

  bool _isRecording = false;
  bool _finishing = false;
  bool _speechDetected = false;
  int _loudFrames = 0;
  String? _currentPath;

  double _silenceThresholdDb = -38.0;
  Duration _silenceDuration = const Duration(milliseconds: 1400);

  bool get isRecording => _isRecording;

  void Function(double amplitudeNormalized)? onAmplitudeChanged;
  void Function(String path)? onSpeechComplete;
  void Function()? onNoSpeech;

  Future<bool> hasPermission() async {
    try {
      return await _recorder.hasPermission();
    } catch (_) {
      return false;
    }
  }

  /// Starts recording audio to a temporary WAV file.
  Future<String> startRecording({
    double silenceThresholdDb = -38.0,
    Duration silenceDuration = const Duration(milliseconds: 1400),
    Duration maxDuration = const Duration(seconds: 25),
    Duration noSpeechTimeout = const Duration(seconds: 6),
    void Function(String path)? onSpeechComplete,
    void Function()? onNoSpeech,
  }) async {
    await cancelRecording();

    if (!await hasPermission()) {
      throw AudioPermissionException(
        'Microphone permission is required. Enable it in Android Settings > Apps > NETRA > Permissions.',
      );
    }

    final tempDir = await getTemporaryDirectory();
    final filePath =
        '${tempDir.path}${Platform.pathSeparator}netra_input_${DateTime.now().millisecondsSinceEpoch}.wav';

    await _recorder.start(
      const RecordConfig(
        encoder: AudioEncoder.wav,
        bitRate: 128000,
        sampleRate: 16000,
        numChannels: 1,
      ),
      path: filePath,
    );

    _isRecording = true;
    _finishing = false;
    _speechDetected = false;
    _loudFrames = 0;
    _currentPath = filePath;
    _silenceThresholdDb = silenceThresholdDb;
    _silenceDuration = silenceDuration;
    this.onSpeechComplete = onSpeechComplete;
    this.onNoSpeech = onNoSpeech;

    _noSpeechTimer = Timer(noSpeechTimeout, () {
      if (_isRecording && !_speechDetected) {
        _handleNoSpeech();
      }
    });
    _maxDurationTimer = Timer(maxDuration, () {
      if (_isRecording) {
        _finishAfterSpeech();
      }
    });

    _amplitudeSubscription?.cancel();
    _amplitudeSubscription = _recorder
        .onAmplitudeChanged(const Duration(milliseconds: 80))
        .listen(_onAmplitude, onError: (_) {}, cancelOnError: false);

    return filePath;
  }

  void _onAmplitude(Amplitude amp) {
    if (!_isRecording) return;
    final currentDb = amp.current;
    final normalized = ((currentDb + 60.0) / 60.0).clamp(0.0, 1.0).toDouble();
    onAmplitudeChanged?.call(normalized);

    if (currentDb >= _silenceThresholdDb) {
      _loudFrames++;
      if (_loudFrames >= 2) {
        _speechDetected = true;
        _noSpeechTimer?.cancel();
        _noSpeechTimer = null;
        _silenceTimer?.cancel();
        _silenceTimer = null;
      }
    } else {
      _loudFrames = 0;
      if (_speechDetected && _silenceTimer == null) {
        _silenceTimer = Timer(_silenceDuration, () {
          _silenceTimer = null;
          if (_isRecording && _speechDetected) {
            _finishAfterSpeech();
          }
        });
      }
    }
  }

  Future<void> _finishAfterSpeech() async {
    if (!_isRecording || _finishing) return;
    _finishing = true;
    final hadSpeech = _speechDetected;
    final path = await _stopInternal();
    _finishing = false;
    if (path == null) return;
    if (hadSpeech) {
      onSpeechComplete?.call(path);
    } else {
      await _deleteQuietly(path);
    }
  }

  Future<void> _handleNoSpeech() async {
    if (!_isRecording || _finishing) return;
    _finishing = true;
    final path = await _stopInternal();
    _finishing = false;
    if (path != null) {
      await _deleteQuietly(path);
    }
    onNoSpeech?.call();
  }

  /// Stops recording manually and returns the file path if usable.
  Future<String?> stopRecording() async {
    if (!_isRecording) return null;
    final path = await _stopInternal();
    if (path == null) return null;

    // Keep clips that contain speech or are long enough to plausibly contain speech.
    int size = 0;
    try {
      size = await File(path).length();
    } catch (_) {}
    if (!_speechDetected && size < 6000) {
      await _deleteQuietly(path);
      return null;
    }
    return path;
  }

  Future<void> cancelRecording() async {
    if (!_isRecording) return;
    final path = await _stopInternal();
    if (path != null) {
      await _deleteQuietly(path);
    }
  }

  Future<String?> _stopInternal() async {
    if (!_isRecording) return null;
    _isRecording = false;
    _cancelTimers();
    final sub = _amplitudeSubscription;
    _amplitudeSubscription = null;
    await sub?.cancel();

    String? path;
    try {
      path = await _recorder.stop();
    } catch (_) {
      path = _currentPath;
    }
    path ??= _currentPath;
    _currentPath = null;
    onAmplitudeChanged?.call(0.0);
    return path;
  }

  void _cancelTimers() {
    _silenceTimer?.cancel();
    _silenceTimer = null;
    _noSpeechTimer?.cancel();
    _noSpeechTimer = null;
    _maxDurationTimer?.cancel();
    _maxDurationTimer = null;
  }

  static Future<void> deleteFile(String? path) async {
    if (path == null || path.isEmpty) return;
    await _deleteQuietly(path);
  }

  static Future<void> _deleteQuietly(String path) async {
    try {
      final file = File(path);
      if (await file.exists()) await file.delete();
    } catch (_) {
      // Ignore cleanup failures.
    }
  }

  Future<void> dispose() async {
    await cancelRecording();
    _cancelTimers();
    try {
      await _recorder.dispose();
    } catch (_) {}
  }
}
