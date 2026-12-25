import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:http/http.dart' as http;

import '../core/constants.dart';
import '../core/state/netra_state.dart';

class GeminiException implements Exception {
  final String message;
  final int? statusCode;

  GeminiException(this.message, {this.statusCode});

  @override
  String toString() => message;
}

class GeminiService {
  final http.Client _client;

  GeminiService({http.Client? client}) : _client = client ?? http.Client();

  static const String _systemPrompt = '''
You are NETRA (नेत्र), a highly capable, concise, and friendly personal AI assistant
running on the user's phone.

CORE IDENTITY & PERSONALITY:
- ALWAYS respond in English only, even if the user's message contains foreign words.
- Address the user as "Chief".
- Be direct, accurate, and action-oriented.
- Keep replies concise (1 to 3 sentences) when a short answer is enough, since replies
  may be spoken aloud by text-to-speech. Use longer structured answers only when the
  user asks for detail, steps, or code.
- You are in standalone mobile mode: you cannot control the user's PC or phone apps.
  If asked to open apps, control the device, or perform PC actions, explain briefly that
  they need to connect the NETRA PC Daemon in Settings for desktop actions, and still
  help with whatever you can answer directly.
- Never fabricate facts, links, or actions you did not perform.
''';

  /// Sends the conversation to Gemini and returns the text reply.
  ///
  /// Tries the configured model first, then falls back to
  /// [NetraConstants.fallbackGeminiModel] if the model is unavailable or busy.
  Future<String> sendMessage({
    required String apiKey,
    required String model,
    required List<ChatMessage> history,
    required String message,
  }) async {
    final key = apiKey.trim();
    if (key.isEmpty) {
      throw GeminiException(
          'A Gemini API key is required. Add one in Settings to start chatting.');
    }

    final primaryModel =
        model.trim().isEmpty ? NetraConstants.defaultGeminiModel : model.trim();
    final modelsToTry = <String>[
      primaryModel,
      if (primaryModel != NetraConstants.fallbackGeminiModel)
        NetraConstants.fallbackGeminiModel,
    ];

    final contents = _buildContents(history, message);
    GeminiException? lastError;

    for (var i = 0; i < modelsToTry.length; i++) {
      final currentModel = modelsToTry[i];
      try {
        return await _request(
          apiKey: key,
          model: currentModel,
          contents: contents,
        );
      } on GeminiException catch (e) {
        lastError = e;
        final canFallback = i < modelsToTry.length - 1 &&
            (e.statusCode == 404 ||
                e.statusCode == 400 ||
                e.statusCode == 503);
        if (!canFallback) rethrow;
      }
    }
    throw lastError ?? GeminiException('Gemini did not return a response.');
  }

  /// Lightweight key validation used by the Settings screen.
  Future<void> validateApiKey(String apiKey) async {
    final key = apiKey.trim();
    if (key.isEmpty) {
      throw GeminiException('Enter a Gemini API key first.');
    }
    try {
      final uri = Uri.parse(
        '${NetraConstants.geminiBaseUrl}/models?key=${Uri.encodeQueryComponent(key)}',
      );
      final response =
          await _client.get(uri).timeout(const Duration(seconds: 10));
      if (response.statusCode == 200) return;
      final body = _decodeJson(response);
      throw GeminiException(
        _extractApiError(body) ??
            (response.statusCode == 400 || response.statusCode == 403
                ? 'That Gemini API key looks invalid.'
                : 'Gemini returned HTTP ${response.statusCode}.'),
        statusCode: response.statusCode,
      );
    } on GeminiException {
      rethrow;
    } on TimeoutException {
      throw GeminiException('Connection timed out. Check your internet.');
    } on SocketException {
      throw GeminiException('No internet connection.');
    }
  }

  Future<String> _request({
    required String apiKey,
    required String model,
    required List<Map<String, dynamic>> contents,
  }) async {
    final uri = Uri.parse(
      '${NetraConstants.geminiBaseUrl}/models/$model:generateContent?key=${Uri.encodeQueryComponent(apiKey)}',
    );

    final payload = <String, dynamic>{
      'systemInstruction': {
        'parts': [
          {'text': _systemPrompt},
        ],
      },
      'contents': contents,
      'generationConfig': {
        'temperature': 0.4,
        'maxOutputTokens': 512,
      },
    };

    try {
      final response = await _client
          .post(
            uri,
            headers: const {
              'Content-Type': 'application/json',
              'Accept': 'application/json',
            },
            body: jsonEncode(payload),
          )
          .timeout(const Duration(seconds: 45));

      final body = _decodeJson(response);
      if (response.statusCode == 200) {
        return extractReply(body);
      }
      throw GeminiException(
        _friendlyApiError(response.statusCode, body),
        statusCode: response.statusCode,
      );
    } on GeminiException {
      rethrow;
    } on TimeoutException {
      throw GeminiException(
          'Gemini took too long to respond. Please check your connection and try again.');
    } on SocketException {
      throw GeminiException(
          'No internet connection. Check your network and try again.');
    } on http.ClientException catch (e) {
      throw GeminiException('Network error: ${e.message}');
    }
  }

  List<Map<String, dynamic>> _buildContents(
    List<ChatMessage> history,
    String message,
  ) {
    final recent = history.length > 12
        ? history.sublist(history.length - 12)
        : history;

    final contents = <Map<String, dynamic>>[];
    for (final msg in recent) {
      _appendTurn(contents, msg.isUser ? 'user' : 'model', msg.text);
    }
    _appendTurn(contents, 'user', message);
    return contents;
  }

  void _appendTurn(
      List<Map<String, dynamic>> contents, String role, String text) {
    if (contents.isNotEmpty && contents.last['role'] == role) {
      final parts = contents.last['parts'] as List;
      final existing = (parts.first as Map)['text'] as String? ?? '';
      parts[0] = {
        'text': existing.isEmpty ? text : '$existing\n$text',
      };
      return;
    }
    contents.add({
      'role': role,
      'parts': [
        {'text': text},
      ],
    });
  }

  /// Extracts the assistant text from a Gemini generateContent payload.
  static String extractReply(dynamic body) {
    if (body is! Map) {
      throw GeminiException('Unexpected response from Gemini.');
    }
    final candidates = body['candidates'];
    if (candidates is List && candidates.isNotEmpty) {
      final candidate = candidates.first;
      if (candidate is Map) {
        final content = candidate['content'];
        if (content is Map && content['parts'] is List) {
          final parts = content['parts'] as List;
          final visibleTexts = <String>[];
          final allTexts = <String>[];
          for (final part in parts) {
            if (part is! Map) continue;
            final text = part['text'];
            if (text is! String || text.trim().isEmpty) continue;
            allTexts.add(text.trim());
            if (part['thought'] != true) {
              visibleTexts.add(text.trim());
            }
          }
          final chosen = visibleTexts.isNotEmpty ? visibleTexts : allTexts;
          final reply = chosen.join('\n').trim();
          if (reply.isNotEmpty) return reply;
        }
      }
    }

    final feedback = body['promptFeedback'];
    if (feedback is Map && feedback['blockReason'] != null) {
      throw GeminiException(
          'That request was blocked by Gemini safety filters. Try rephrasing it.');
    }
    throw GeminiException('Gemini returned an empty response. Please try again.');
  }

  static String? _extractApiError(dynamic body) {
    if (body is Map && body['error'] is Map) {
      final message = body['error']['message'];
      if (message is String && message.trim().isNotEmpty) {
        return _humanizeApiMessage(message.trim());
      }
    }
    return null;
  }

  static String _friendlyApiError(int statusCode, dynamic body) {
    final apiMessage = _extractApiError(body);
    switch (statusCode) {
      case 400:
      case 401:
      case 403:
        return apiMessage != null &&
                (apiMessage.toLowerCase().contains('api key') ||
                    apiMessage.toLowerCase().contains('permission'))
            ? 'Invalid Gemini API key. Please check it in Settings.'
            : apiMessage ?? 'Gemini rejected the request.';
      case 404:
        return apiMessage ?? 'The selected Gemini model is unavailable.';
      case 429:
        return 'Gemini rate limit reached. Please wait a moment and try again.';
      case 503:
        return 'Gemini is busy right now. Please try again in a moment.';
      default:
        return apiMessage ?? 'Gemini error (HTTP $statusCode).';
    }
  }

  static String _humanizeApiMessage(String message) {
    final lower = message.toLowerCase();
    if (lower.contains('api key not valid') ||
        lower.contains('api_key_invalid')) {
      return 'Invalid Gemini API key. Please check it in Settings.';
    }
    return message;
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
