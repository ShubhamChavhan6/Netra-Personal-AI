import 'dart:convert';
import 'dart:io';
import 'package:http/http.dart' as http;
import 'package:http_parser/http_parser.dart';
import '../core/constants.dart';

class GroqService {
  final String? _apiKey;

  GroqService({String? apiKey}) : _apiKey = apiKey;

  /// Sends an audio file (e.g. m4a or wav) to Groq Whisper STT (whisper-large-v3).
  Future<String> transcribeAudioFile(String audioFilePath, {String? overrideApiKey}) async {
    final apiKey = overrideApiKey ?? _apiKey;
    if (apiKey == null || apiKey.isEmpty) {
      throw Exception('Groq API Key is missing. Please provide it in settings or environment.');
    }

    final file = File(audioFilePath);
    if (!await file.exists()) {
      throw Exception('Audio file does not exist at: $audioFilePath');
    }

    final uri = Uri.parse(NetraConstants.groqWhisperUrl);
    final request = http.MultipartRequest('POST', uri)
      ..headers['Authorization'] = 'Bearer $apiKey'
      ..fields['model'] = 'whisper-large-v3'
      ..fields['temperature'] = '0.0'
      ..fields['response_format'] = 'json';

    final extension = audioFilePath.split('.').last.toLowerCase();
    final mimeType = extension == 'm4a' ? 'audio/m4a' : 'audio/wav';

    request.files.add(
      await http.MultipartFile.fromPath(
        'file',
        audioFilePath,
        contentType: MediaType.parse(mimeType),
      ),
    );

    final streamedResponse = await request.send().timeout(const Duration(seconds: 20));
    final response = await http.Response.fromStream(streamedResponse);

    if (response.statusCode == 200) {
      final json = jsonDecode(response.body);
      final text = (json['text'] as String?)?.trim() ?? '';
      return text;
    } else {
      throw Exception('Groq Whisper STT failed [${response.statusCode}]: ${response.body}');
    }
  }
}
