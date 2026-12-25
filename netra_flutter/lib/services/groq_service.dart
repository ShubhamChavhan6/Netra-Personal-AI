import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:http/http.dart' as http;
import 'package:http_parser/http_parser.dart';

import '../core/constants.dart';

class GroqException implements Exception {
  final String message;
  final int? statusCode;

  GroqException(this.message, {this.statusCode});

  @override
  String toString() => message;
}

class GroqService {
  final http.Client _client;

  GroqService({http.Client? client}) : _client = client ?? http.Client();

  /// Sends an audio file (e.g. wav or m4a) to Groq Whisper STT.
  Future<String> transcribeAudioFile(
    String audioFilePath, {
    required String apiKey,
  }) async {
    final key = apiKey.trim();
    if (key.isEmpty) {
      throw GroqException(
          'A Groq API key is required for voice input. Add one in Settings.');
    }

    final file = File(audioFilePath);
    if (!await file.exists()) {
      throw GroqException('Audio recording was not found.');
    }

    try {
      final request = http.MultipartRequest(
        'POST',
        Uri.parse(NetraConstants.groqWhisperUrl),
      )
        ..headers['Authorization'] = 'Bearer $key'
        ..headers['Accept'] = 'application/json'
        ..fields['model'] = NetraConstants.defaultGroqModel
        ..fields['temperature'] = '0.0'
        ..fields['language'] = 'en'
        ..fields['response_format'] = 'json'
        ..fields['prompt'] =
            'Hey Netra, open Chrome, search the web, launch Spotify, play YouTube.';

      request.files.add(
        await http.MultipartFile.fromPath(
          'file',
          audioFilePath,
          contentType: _mediaTypeForPath(audioFilePath),
        ),
      );

      final streamed =
          await _client.send(request).timeout(const Duration(seconds: 30));
      final response = await http.Response.fromStream(streamed);
      final body = _decodeJson(response);

      if (response.statusCode == 200) {
        final text = (body is Map ? body['text'] as String? : null)?.trim();
        if (text == null || text.isEmpty) {
          throw GroqException(
              'I could not make out any speech. Please try again.');
        }
        return text;
      }

      String? apiError;
      if (body is Map && body['error'] is Map) {
        apiError = body['error']['message'] as String?;
      }
      throw GroqException(
        apiError ??
            (response.statusCode == 401
                ? 'Invalid Groq API key. Please check it in Settings.'
                : response.statusCode == 429
                    ? 'Groq rate limit reached. Please wait a moment and try again.'
                    : 'Speech recognition failed (HTTP ${response.statusCode}).'),
        statusCode: response.statusCode,
      );
    } on GroqException {
      rethrow;
    } on TimeoutException {
      throw GroqException('Speech recognition timed out. Please try again.');
    } on SocketException {
      throw GroqException(
          'No internet connection. Check your network and try again.');
    } on http.ClientException catch (e) {
      throw GroqException('Network error: ${e.message}');
    }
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

  dynamic _decodeJson(http.Response response) {
    if (response.bodyBytes.isEmpty) return null;
    try {
      return jsonDecode(utf8.decode(response.bodyBytes));
    } catch (_) {
      return null;
    }
  }

  void dispose() {
    _client.close();
  }
}
