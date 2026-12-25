import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:netra_flutter/core/state/netra_state.dart';
import 'package:netra_flutter/services/gemini_service.dart';

Map<String, dynamic> _successBody(List<Map<String, dynamic>> parts) => {
      'candidates': [
        {
          'content': {'role': 'model', 'parts': parts},
        },
      ],
    };

void main() {
  group('GeminiService.extractReply', () {
    test('returns visible text and ignores thought parts', () {
      final body = _successBody([
        {'text': 'internal reasoning', 'thought': true},
        {'text': 'Hello Chief!'},
      ]);
      expect(GeminiService.extractReply(body), 'Hello Chief!');
    });

    test('joins multiple visible parts', () {
      final body = _successBody([
        {'text': 'Line one.'},
        {'text': 'Line two.'},
      ]);
      expect(GeminiService.extractReply(body), 'Line one.\nLine two.');
    });

    test('falls back to thought text when no visible text exists', () {
      final body = _successBody([
        {'text': 'Only part', 'thought': true},
      ]);
      expect(GeminiService.extractReply(body), 'Only part');
    });

    test('maps safety blocks to a friendly error', () {
      final body = {
        'promptFeedback': {'blockReason': 'SAFETY'},
      };
      expect(
        () => GeminiService.extractReply(body),
        throwsA(
          isA<GeminiException>().having(
            (e) => e.message,
            'message',
            contains('safety filters'),
          ),
        ),
      );
    });

    test('throws on malformed or empty payloads', () {
      expect(
        () => GeminiService.extractReply(<String, dynamic>{}),
        throwsA(isA<GeminiException>()),
      );
      expect(
        () => GeminiService.extractReply('not a map'),
        throwsA(isA<GeminiException>()),
      );
    });
  });

  group('GeminiService.sendMessage', () {
    test('posts conversation with system instruction and parses response',
        () async {
      late http.Request captured;
      final service = GeminiService(
        client: MockClient((request) async {
          captured = request;
          return http.Response(
            jsonEncode(_successBody([
              {'text': 'thinking...', 'thought': true},
              {'text': 'Hello Chief, ready to help.'},
            ])),
            200,
            headers: {'content-type': 'application/json'},
          );
        }),
      );
      addTearDown(service.dispose);

      final reply = await service.sendMessage(
        apiKey: 'test-key',
        model: 'gemini-3.5-flash-lite',
        history: [
          ChatMessage(text: 'Hi', isUser: true),
          ChatMessage(text: 'Hello Chief.', isUser: false),
        ],
        message: 'What can you do?',
      );

      expect(reply, 'Hello Chief, ready to help.');
      expect(captured.method, 'POST');
      expect(
        captured.url.path,
        '/v1beta/models/gemini-3.5-flash-lite:generateContent',
      );
      expect(captured.url.queryParameters['key'], 'test-key');

      final payload = jsonDecode(captured.body) as Map<String, dynamic>;
      expect(payload['systemInstruction'], isA<Map>());
      final contents = payload['contents'] as List;
      expect(contents, hasLength(3));
      expect((contents[0] as Map)['role'], 'user');
      expect((contents[1] as Map)['role'], 'model');
      expect((contents[2] as Map)['role'], 'user');
    });

    test('falls back to the fallback model when primary returns 404', () async {
      final requestedModels = <String>[];
      final service = GeminiService(
        client: MockClient((request) async {
          final model = request.url.pathSegments.last.split(':').first;
          requestedModels.add(model);
          if (model == 'gemini-3.5-flash-lite') {
            return http.Response(
              jsonEncode({
                'error': {'message': 'models/gemini-3.5-flash-lite not found'},
              }),
              404,
              headers: {'content-type': 'application/json'},
            );
          }
          return http.Response(
            jsonEncode(_successBody([
              {'text': 'Fallback reply'}
            ])),
            200,
            headers: {'content-type': 'application/json'},
          );
        }),
      );
      addTearDown(service.dispose);

      final reply = await service.sendMessage(
        apiKey: 'test-key',
        model: 'gemini-3.5-flash-lite',
        history: const [],
        message: 'Hello',
      );

      expect(reply, 'Fallback reply');
      expect(requestedModels, ['gemini-3.5-flash-lite', 'gemini-flash-latest']);
    });

    test('does not retry on rate limits and maps 429 message', () async {
      var calls = 0;
      final service = GeminiService(
        client: MockClient((request) async {
          calls++;
          return http.Response(
            jsonEncode({
              'error': {'message': 'Resource exhausted'},
            }),
            429,
            headers: {'content-type': 'application/json'},
          );
        }),
      );
      addTearDown(service.dispose);

      await expectLater(
        service.sendMessage(
          apiKey: 'test-key',
          model: 'gemini-3.5-flash-lite',
          history: const [],
          message: 'Hello',
        ),
        throwsA(
          isA<GeminiException>()
              .having((e) => e.statusCode, 'statusCode', 429)
              .having((e) => e.message, 'message', contains('rate limit')),
        ),
      );
      expect(calls, 1);
    });

    test('maps invalid API key errors to a friendly message', () async {
      final service = GeminiService(
        client: MockClient((request) async {
          return http.Response(
            jsonEncode({
              'error': {
                'message': 'API key not valid. Please pass a valid API key.',
              },
            }),
            400,
            headers: {'content-type': 'application/json'},
          );
        }),
      );
      addTearDown(service.dispose);

      await expectLater(
        service.sendMessage(
          apiKey: 'bad-key',
          model: 'gemini-3.5-flash-lite',
          history: const [],
          message: 'Hello',
        ),
        throwsA(
          isA<GeminiException>().having(
            (e) => e.message,
            'message',
            'Invalid Gemini API key. Please check it in Settings.',
          ),
        ),
      );
    });

    test('rejects empty API key without making a request', () async {
      var called = false;
      final service = GeminiService(
        client: MockClient((request) async {
          called = true;
          return http.Response('{}', 200);
        }),
      );
      addTearDown(service.dispose);

      await expectLater(
        service.sendMessage(
          apiKey: '   ',
          model: 'gemini-3.5-flash-lite',
          history: const [],
          message: 'Hello',
        ),
        throwsA(isA<GeminiException>()),
      );
      expect(called, isFalse);
    });
  });

  group('GeminiService.validateApiKey', () {
    test('accepts HTTP 200 and rejects bad keys', () async {
      final ok = GeminiService(
        client: MockClient((request) async => http.Response('{}', 200)),
      );
      addTearDown(ok.dispose);
      await ok.validateApiKey('good');

      final bad = GeminiService(
        client: MockClient((request) async {
          return http.Response(
            jsonEncode({
              'error': {'message': 'API key not valid.'},
            }),
            400,
          );
        }),
      );
      addTearDown(bad.dispose);
      await expectLater(
        bad.validateApiKey('bad'),
        throwsA(isA<GeminiException>()),
      );
    });
  });
}
