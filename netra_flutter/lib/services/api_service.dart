import 'dart:convert';
import 'dart:io';
import 'package:http/http.dart' as http;
import '../core/constants.dart';

class ApiService {
  String _baseUrl;

  ApiService({String? baseUrl})
      : _baseUrl = baseUrl ?? _resolveDefaultBaseUrl();

  static String _resolveDefaultBaseUrl() {
    if (Platform.isAndroid) {
      // Default Android emulator loopback. On a physical Android phone, configure via settings to host PC IP.
      return NetraConstants.androidEmulatorBackendUrl;
    }
    return NetraConstants.defaultBackendUrl;
  }

  void setBaseUrl(String url) {
    _baseUrl = url.replaceAll(RegExp(r'/+$'), '');
  }

  String get baseUrl => _baseUrl;

  /// Verifies connection to the NETRA Spring Boot backend.
  Future<bool> checkHealth() async {
    try {
      final response = await http
          .get(Uri.parse('$_baseUrl/api/health'))
          .timeout(const Duration(seconds: 3));
      if (response.statusCode == 200) {
        final data = jsonDecode(response.body);
        return data['status'] == 'online';
      }
      return false;
    } catch (_) {
      return false;
    }
  }

  /// Dispatches the user's recognized text prompt to NETRA's LangChain4j + Gemini core.
  Future<String> sendChatMessage(String message) async {
    final response = await http.post(
      Uri.parse('$_baseUrl/api/chat'),
      headers: {'Content-Type': 'application/json'},
      body: jsonEncode({'message': message}),
    ).timeout(const Duration(seconds: 30));

    if (response.statusCode == 200) {
      final data = jsonDecode(response.body);
      return data['reply'] as String? ?? 'No response received.';
    } else {
      throw Exception('Server returned ${response.statusCode}: ${response.body}');
    }
  }

  /// Sends stop command to cancel active speech/reasoning.
  Future<void> stopVoice() async {
    try {
      await http.post(Uri.parse('$_baseUrl/api/voice/stop'));
    } catch (_) {}
  }

  /// Puts voice listener into sleep mode.
  Future<void> sleepVoice() async {
    try {
      await http.post(Uri.parse('$_baseUrl/api/voice/sleep'));
    } catch (_) {}
  }

  /// Wakes voice listener from sleep mode.
  Future<void> wakeVoice() async {
    try {
      await http.post(Uri.parse('$_baseUrl/api/voice/wake'));
    } catch (_) {}
  }
}
