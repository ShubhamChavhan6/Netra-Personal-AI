import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:http/http.dart' as http;
import 'package:http_parser/http_parser.dart';

import '../core/constants.dart';

class ApiException implements Exception {
  final int? statusCode;
  final String message;

  ApiException(this.message, {this.statusCode});

  @override
  String toString() => message;
}

class ApiService {
  final http.Client _client;
  String _baseUrl;

  ApiService({http.Client? client, String? baseUrl})
      : _client = client ?? http.Client(),
        _baseUrl = (baseUrl ?? _defaultBaseUrl()).replaceAll(RegExp(r'/+$'), '');

  static String _defaultBaseUrl() {
    if (Platform.isAndroid) {
      return NetraConstants.androidEmulatorBackendUrl;
    }
    return NetraConstants.defaultBackendUrl;
  }

  void setBaseUrl(String url) {
    final cleaned = url.trim().replaceAll(RegExp(r'/+$'), '');
    if (cleaned == _baseUrl) return;
    _baseUrl = cleaned;
  }

  String get baseUrl => _baseUrl;

  /// Verifies connection to the NETRA Spring Boot backend.
  Future<bool> checkHealth({Duration timeout = const Duration(seconds: 4)}) async {
    if (_baseUrl.isEmpty) return false;
    try {
      final response = await _client
          .get(Uri.parse('$_baseUrl/api/health'))
          .timeout(timeout);
      if (response.statusCode == 200) {
        final data = jsonDecode(utf8.decode(response.bodyBytes));
        return data is Map && data['status'] == 'online';
      }
      return false;
    } catch (_) {
      return false;
    }
  }

  /// Dispatches the user's recognized text prompt to NETRA's LangChain4j + Gemini core.
  Future<String> sendChatMessage(String message) async {
    try {
      final response = await _client
          .post(
            Uri.parse('$_baseUrl/api/chat'),
            headers: const {
              'Content-Type': 'application/json',
              'Accept': 'application/json',
            },
            body: jsonEncode({'message': message}),
          )
          .timeout(const Duration(seconds: 45));

      final body = _decodeJson(response);
      if (response.statusCode == 200) {
        return (body is Map ? body['reply'] as String? : null) ??
            'No response received.';
      }
      throw ApiException(
        _extractErrorMessage(body) ??
            'Server returned HTTP ${response.statusCode}.',
        statusCode: response.statusCode,
      );
    } on ApiException {
      rethrow;
    } on TimeoutException {
      throw ApiException(
          'The NETRA server took too long to respond. Check your connection and try again.');
    } on SocketException {
      throw ApiException(
          'Cannot reach the NETRA server. Make sure the daemon is running and the URL is correct.');
    } catch (e) {
      throw ApiException('Communication error: $e');
    }
  }

  /// Uploads a recorded WAV clip to the daemon so speech-to-text uses the
  /// server's Groq key instead of requiring one on the phone.
  Future<String> transcribeAudioFile(String audioFilePath) async {
    final file = File(audioFilePath);
    if (!await file.exists()) {
      throw ApiException('Audio recording was not found.');
    }
    try {
      final request = http.MultipartRequest(
        'POST',
        Uri.parse('$_baseUrl/api/transcribe'),
      )
        ..headers['Accept'] = 'application/json'
        ..files.add(await http.MultipartFile.fromPath(
          'file',
          audioFilePath,
          contentType: _mediaTypeForPath(audioFilePath),
        ));

      final streamed = await _client.send(request).timeout(const Duration(seconds: 35));
      final response = await http.Response.fromStream(streamed);
      final body = _decodeJson(response);

      if (response.statusCode == 200) {
        final text = body is Map ? (body['text'] as String? ?? '').trim() : '';
        if (text.isEmpty) {
          throw ApiException('Could not understand the audio. Please try again.',
              statusCode: 422);
        }
        return text;
      }
      throw ApiException(
        _extractErrorMessage(body) ??
            'Transcription failed (HTTP ${response.statusCode}).',
        statusCode: response.statusCode,
      );
    } on ApiException {
      rethrow;
    } on TimeoutException {
      throw ApiException(
          'Speech recognition timed out. Please try again.', statusCode: 408);
    } on SocketException {
      throw ApiException(
          'Cannot reach the NETRA server. Check your connection.', statusCode: 503);
    }
  }

  /// Sends stop command to cancel active speech/reasoning.
  Future<void> stopVoice() async {
    await _fireAndForget('/api/voice/stop');
  }

  Future<void> clearChat() async {
    await _fireAndForget('/api/chat/clear');
  }

  Future<void> _fireAndForget(String path) async {
    if (_baseUrl.isEmpty) return;
    try {
      await _client
          .post(Uri.parse('$_baseUrl$path'))
          .timeout(const Duration(seconds: 3));
    } catch (_) {
      // Best-effort control call — ignore connection errors.
    }
  }

  dynamic _decodeJson(http.Response response) {
    if (response.bodyBytes.isEmpty) return null;
    try {
      return jsonDecode(utf8.decode(response.bodyBytes));
    } catch (_) {
      return null;
    }
  }

  String? _extractErrorMessage(dynamic body) {
    if (body is! Map) return null;
    for (final key in const ['error', 'reply', 'message']) {
      final value = body[key];
      if (value is String && value.trim().isNotEmpty) return value.trim();
    }
    return null;
  }

  MediaType _mediaTypeForPath(String path) {
    final lower = path.toLowerCase();
    if (lower.endsWith('.m4a') || lower.endsWith('.mp4')) {
      return MediaType('audio', 'mp4');
    }
    if (lower.endsWith('.mp3')) return MediaType('audio', 'mpeg');
    if (lower.endsWith('.webm')) return MediaType('audio', 'webm');
    return MediaType('audio', 'wav');
  }

  void dispose() {
    _client.close();
  }
}
