import 'dart:async';
import 'dart:io';
import 'package:path_provider/path_provider.dart';
import 'package:record/record.dart';

class AudioService {
  final AudioRecorder _audioRecorder = AudioRecorder();
  StreamSubscription<Amplitude>? _amplitudeSubscription;
  Timer? _silenceTimer;

  bool _isRecording = false;
  bool get isRecording => _isRecording;

  void Function(double amplitudeNormalized)? onAmplitudeChanged;

  /// Check and request microphone permission
  Future<bool> hasPermission() async {
    return await _audioRecorder.hasPermission();
  }

  /// Starts recording audio to a temporary file.
  Future<String> startRecording({
    bool enableSilenceDetection = true,
    double silenceThresholdDb = -35.0,
    Duration silenceDuration = const Duration(milliseconds: 1500),
    void Function(String path)? onSilenceDetected,
  }) async {
    if (_isRecording) {
      await stopRecording();
    }

    final hasPerm = await hasPermission();
    if (!hasPerm) {
      throw Exception('Microphone permission denied.');
    }

    final tempDir = await getTemporaryDirectory();
    final extension = Platform.isAndroid ? 'm4a' : 'wav';
    final filePath = '${tempDir.path}/netra_input_${DateTime.now().millisecondsSinceEpoch}.$extension';

    final encoder = Platform.isAndroid ? AudioEncoder.aacLc : AudioEncoder.wav;

    await _audioRecorder.start(
      RecordConfig(
        encoder: encoder,
        bitRate: 128000,
        sampleRate: 16000,
        numChannels: 1,
      ),
      path: filePath,
    );

    _isRecording = true;

    // Amplitude monitoring for visual effects & silence detection
    _amplitudeSubscription?.cancel();
    _silenceTimer?.cancel();

    _amplitudeSubscription = _audioRecorder
        .onAmplitudeChanged(const Duration(milliseconds: 100))
        .listen((amp) {
      // Normalize dB (-60 to 0) to 0.0 - 1.0
      final currentDb = amp.current;
      final normalized = ((currentDb + 60.0) / 60.0).clamp(0.0, 1.0);
      onAmplitudeChanged?.call(normalized);

      if (enableSilenceDetection && onSilenceDetected != null) {
        if (currentDb < silenceThresholdDb) {
          _silenceTimer ??= Timer(silenceDuration, () async {
            if (_isRecording) {
              final recordedPath = await stopRecording();
              if (recordedPath != null) {
                onSilenceDetected(recordedPath);
              }
            }
          });
        } else {
          _silenceTimer?.cancel();
          _silenceTimer = null;
        }
      }
    });

    return filePath;
  }

  /// Stops recording and returns the completed audio file path.
  Future<String?> stopRecording() async {
    if (!_isRecording) return null;

    _silenceTimer?.cancel();
    _silenceTimer = null;
    await _amplitudeSubscription?.cancel();
    _amplitudeSubscription = null;

    final path = await _audioRecorder.stop();
    _isRecording = false;
    onAmplitudeChanged?.call(0.0);
    return path;
  }

  Future<void> dispose() async {
    await stopRecording();
    await _audioRecorder.dispose();
  }
}
