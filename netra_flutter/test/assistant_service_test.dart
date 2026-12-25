import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';
import 'package:http/http.dart' as http;
import 'package:http/testing.dart';
import 'package:netra_flutter/core/models/app_settings.dart';
import 'package:netra_flutter/services/assistant_service.dart';
import 'package:netra_flutter/services/api_service.dart';
import 'package:netra_flutter/services/gemini_service.dart';
import 'package:netra_flutter/services/groq_service.dart';

void main() {
  late Directory tempDir;

  setUp(() async {
    tempDir = await Directory.systemTemp.createTemp('netra_test_');
  });

  tearDown(() async {
    if (await tempDir.exists()) {
      await tempDir.delete(recursive: true);
    }
  });

  Future<File> writeClip(String name) async {
    final file = File('${tempDir.path}${Platform.pathSeparator}$name');
    await file.writeAsBytes(List<int>.filled(2048, 0));
    return file;
  }

  group('AssistantService direct mode', () {
    test('routes chat to Gemini and keeps conversation history', () async {
      final requestBodies = <Map<String, dynamic>>[];
      final gemini = GeminiService(
        client: MockClient((request) async {
          requestBodies.add(jsonDecode(request.body) as Map<String, dynamic>);
          return http.Response(
            jsonEncode({
              'candidates': [
                {
                  'content': {
                    'parts': [
                      {'text': 'Reply ${requestBodies.length}'}
                    ],
                  },
                },
              ],
            }),
            200,
            headers: {'content-type': 'application/json'},
          );
        }),
      );
      final assistant = AssistantService(
        settings: const AppSettings(
          mode: AssistantBackendMode.direct,
          geminiApiKey: 'test-key',
          onboarded: true,
        ),
        api: ApiService(
          client: MockClient((_) async => http.Response('{}', 200)),
          baseUrl: 'http://localhost:1',
        ),
        gemini: gemini,
        groq: GroqService(
          client: MockClient((_) async => http.Response('{}', 200)),
        ),
      );
      addTearDown(assistant.dispose);

      expect(await assistant.checkHealth(), isTrue);
      expect(await assistant.sendMessage('First'), 'Reply 1');
      expect(await assistant.sendMessage('Second'), 'Reply 2');

      expect(requestBodies.first['contents'], hasLength(1));
      expect(requestBodies.last['contents'], hasLength(3));

      await assistant.clearHistory();
      requestBodies.clear();
      await assistant.sendMessage('Fresh');
      expect(requestBodies.single['contents'], hasLength(1));
    });

    test('switching backend mode clears local history', () async {
      final requestBodies = <Map<String, dynamic>>[];
      final gemini = GeminiService(
        client: MockClient((request) async {
          requestBodies.add(jsonDecode(request.body) as Map<String, dynamic>);
          return http.Response(
            jsonEncode({
              'candidates': [
                {
                  'content': {
                    'parts': [
                      {'text': 'ok'}
                    ],
                  },
                },
              ],
            }),
            200,
            headers: {'content-type': 'application/json'},
          );
        }),
      );
      final assistant = AssistantService(
        settings: const AppSettings(
          mode: AssistantBackendMode.direct,
          geminiApiKey: 'test-key',
          onboarded: true,
        ),
        api: ApiService(
          client: MockClient((_) async => http.Response('{}', 200)),
          baseUrl: 'http://localhost:1',
        ),
        gemini: gemini,
        groq: GroqService(
          client: MockClient((_) async => http.Response('{}', 200)),
        ),
      );
      addTearDown(assistant.dispose);

      await assistant.sendMessage('Hello');
      assistant.updateSettings(
        assistant.settings.copyWith(mode: AssistantBackendMode.daemon),
      );
      assistant.updateSettings(
        assistant.settings.copyWith(mode: AssistantBackendMode.direct),
      );
      requestBodies.clear();
      await assistant.sendMessage('After switch');
      expect(requestBodies.single['contents'], hasLength(1));
    });

    test('voice without Groq key gives actionable error', () async {
      final file = await writeClip('clip.wav');
      final assistant = AssistantService(
        settings: const AppSettings(
          mode: AssistantBackendMode.direct,
          geminiApiKey: 'test-key',
          onboarded: true,
        ),
        api: ApiService(
          client: MockClient((_) async => http.Response('{}', 200)),
          baseUrl: 'http://localhost:1',
        ),
        gemini: GeminiService(
          client: MockClient((_) async => http.Response('{}', 200)),
        ),
        groq: GroqService(
          client: MockClient((_) async => http.Response('{}', 500)),
        ),
      );
      addTearDown(assistant.dispose);

      await expectLater(
        assistant.transcribeAudio(file.path),
        throwsA(
          isA<AssistantException>().having(
            (e) => e.message,
            'message',
            contains('Groq API key'),
          ),
        ),
      );
    });
  });

  group('AssistantService daemon mode', () {
    test('checks health and sends chat to daemon', () async {
      final paths = <String>[];
      final api = ApiService(
        client: MockClient((request) async {
          paths.add(request.url.path);
          if (request.url.path == '/api/health') {
            return http.Response(jsonEncode({'status': 'online'}), 200);
          }
          if (request.url.path == '/api/chat') {
            return http.Response(jsonEncode({'reply': 'Daemon reply'}), 200);
          }
          return http.Response('{}', 200);
        }),
        baseUrl: 'http://daemon.local:8080',
      );
      final assistant = AssistantService(
        settings: const AppSettings(
          mode: AssistantBackendMode.daemon,
          backendUrl: 'http://daemon.local:8080',
          onboarded: true,
        ),
        api: api,
        gemini: GeminiService(
          client: MockClient((_) async => http.Response('{}', 200)),
        ),
        groq: GroqService(
          client: MockClient((_) async => http.Response('{}', 200)),
        ),
      );
      addTearDown(assistant.dispose);

      expect(await assistant.checkHealth(), isTrue);
      expect(await assistant.sendMessage('Hello daemon'), 'Daemon reply');
      expect(paths, ['/api/health', '/api/chat']);
    });

    test('uploads audio to daemon /api/transcribe without local Groq key',
        () async {
      final file = await writeClip('voice.wav');
      var daemonCalled = false;
      var groqCalled = false;
      final assistant = AssistantService(
        settings: const AppSettings(
          mode: AssistantBackendMode.daemon,
          backendUrl: 'http://daemon.local:8080',
          onboarded: true,
        ),
        api: ApiService(
          client: MockClient((request) async {
            daemonCalled = true;
            expect(request.url.path, '/api/transcribe');
            expect(request.method, 'POST');
            expect(
              request.headers['content-type'],
              contains('multipart/form-data'),
            );
            return http.Response(
              jsonEncode({'text': 'Open Chrome'}),
              200,
              headers: {'content-type': 'application/json'},
            );
          }),
          baseUrl: 'http://daemon.local:8080',
        ),
        gemini: GeminiService(
          client: MockClient((_) async => http.Response('{}', 200)),
        ),
        groq: GroqService(
          client: MockClient((_) async {
            groqCalled = true;
            return http.Response('{}', 200);
          }),
        ),
      );
      addTearDown(assistant.dispose);

      final text = await assistant.transcribeAudio(file.path);
      expect(text, 'Open Chrome');
      expect(daemonCalled, isTrue);
      expect(groqCalled, isFalse);
    });

    test('falls back to Groq when daemon reports STT unconfigured', () async {
      final file = await writeClip('voice.wav');
      final groqAuthHeaders = <String?>[];
      final assistant = AssistantService(
        settings: const AppSettings(
          mode: AssistantBackendMode.daemon,
          backendUrl: 'http://daemon.local:8080',
          groqApiKey: 'gsk_test_key',
          onboarded: true,
        ),
        api: ApiService(
          client: MockClient((request) async {
            return http.Response(
              jsonEncode({'error': 'Speech recognition is not configured'}),
              503,
            );
          }),
          baseUrl: 'http://daemon.local:8080',
        ),
        gemini: GeminiService(
          client: MockClient((_) async => http.Response('{}', 200)),
        ),
        groq: GroqService(
          client: MockClient((request) async {
            groqAuthHeaders.add(request.headers['authorization']);
            return http.Response(
              jsonEncode({'text': 'Fallback transcript'}),
              200,
              headers: {'content-type': 'application/json'},
            );
          }),
        ),
      );
      addTearDown(assistant.dispose);

      final text = await assistant.transcribeAudio(file.path);
      expect(text, 'Fallback transcript');
      expect(groqAuthHeaders, ['Bearer gsk_test_key']);
    });

    test('daemon 503 without local Groq key explains how to fix it', () async {
      final file = await writeClip('voice.wav');
      final assistant = AssistantService(
        settings: const AppSettings(
          mode: AssistantBackendMode.daemon,
          backendUrl: 'http://daemon.local:8080',
          onboarded: true,
        ),
        api: ApiService(
          client: MockClient((_) async {
            return http.Response(
              jsonEncode({'error': 'Speech recognition is not configured'}),
              503,
            );
          }),
          baseUrl: 'http://daemon.local:8080',
        ),
        gemini: GeminiService(
          client: MockClient((_) async => http.Response('{}', 200)),
        ),
        groq: GroqService(
          client: MockClient((_) async => http.Response('{}', 500)),
        ),
      );
      addTearDown(assistant.dispose);

      await expectLater(
        assistant.transcribeAudio(file.path),
        throwsA(
          isA<AssistantException>().having(
            (e) => e.message,
            'message',
            contains('Voice input is not configured on the server'),
          ),
        ),
      );
    });
  });

  group('ApiService', () {
    test('friendly error messages on server failure', () async {
      final api = ApiService(
        client: MockClient((request) async {
          return http.Response(jsonEncode({'error': 'Model overloaded'}), 500);
        }),
        baseUrl: 'http://daemon.local:8080',
      );
      addTearDown(api.dispose);

      await expectLater(
        api.sendChatMessage('Hi'),
        throwsA(
          isA<ApiException>()
              .having((e) => e.statusCode, 'statusCode', 500)
              .having((e) => e.message, 'message', 'Model overloaded'),
        ),
      );
    });

    test('health check returns false on malformed or offline responses',
        () async {
      final api = ApiService(
        client: MockClient((request) async => http.Response('not json', 200)),
        baseUrl: 'http://daemon.local:8080',
      );
      addTearDown(api.dispose);
      expect(await api.checkHealth(), isFalse);
    });
  });
}
