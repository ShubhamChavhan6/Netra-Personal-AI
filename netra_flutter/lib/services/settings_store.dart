import 'dart:io';

import 'package:flutter_secure_storage/flutter_secure_storage.dart';
import 'package:shared_preferences/shared_preferences.dart';

import '../core/constants.dart';
import '../core/models/app_settings.dart';

/// Persists non-sensitive preferences in SharedPreferences and API keys in
/// Android Keystore-backed secure storage (with an app-private fallback).
class SettingsStore {
  static const _kMode = 'netra_mode';
  static const _kBackendUrl = 'netra_backend_url';
  static const _kGeminiModel = 'netra_gemini_model';
  static const _kOnboarded = 'netra_onboarded';
  static const _kGeminiKey = 'netra_gemini_api_key';
  static const _kGroqKey = 'netra_groq_api_key';
  static const _kGeminiKeyFallback = 'netra_gemini_api_key_fallback';
  static const _kGroqKeyFallback = 'netra_groq_api_key_fallback';

  final SharedPreferences _prefs;
  final FlutterSecureStorage _secureStorage;

  SettingsStore(this._prefs, {FlutterSecureStorage? secureStorage})
      : _secureStorage = secureStorage ?? const FlutterSecureStorage();

  static String defaultBackendUrlForPlatform() {
    if (NetraConstants.envBackendUrl.trim().isNotEmpty) {
      return NetraConstants.envBackendUrl.trim();
    }
    if (Platform.isAndroid) {
      return NetraConstants.androidEmulatorBackendUrl;
    }
    return NetraConstants.defaultBackendUrl;
  }

  Future<AppSettings> load() async {
    final mode = AssistantBackendModeExt.fromString(_prefs.getString(_kMode));
    final backendUrl = _prefs.getString(_kBackendUrl) ??
        defaultBackendUrlForPlatform();
    final geminiModel =
        _prefs.getString(_kGeminiModel) ?? NetraConstants.defaultGeminiModel;
    final onboarded = _prefs.getBool(_kOnboarded) ?? false;

    final geminiKey = await _readSecret(_kGeminiKey, _kGeminiKeyFallback);
    final groqKey = await _readSecret(_kGroqKey, _kGroqKeyFallback);

    return AppSettings(
      mode: mode,
      backendUrl: backendUrl,
      geminiApiKey: geminiKey,
      geminiModel: geminiModel,
      groqApiKey: groqKey,
      onboarded: onboarded,
    );
  }

  Future<void> save(AppSettings settings) async {
    await _prefs.setString(_kMode, settings.mode.storageValue);
    await _prefs.setString(_kBackendUrl, settings.backendUrl.trim());
    await _prefs.setString(
      _kGeminiModel,
      settings.geminiModel.trim().isEmpty
          ? NetraConstants.defaultGeminiModel
          : settings.geminiModel.trim(),
    );
    await _prefs.setBool(_kOnboarded, settings.onboarded);

    await _writeSecret(
        _kGeminiKey, _kGeminiKeyFallback, settings.geminiApiKey.trim());
    await _writeSecret(_kGroqKey, _kGroqKeyFallback, settings.groqApiKey.trim());
  }

  Future<String> _readSecret(String secureKey, String fallbackKey) async {
    try {
      final value = await _secureStorage.read(key: secureKey);
      if (value != null && value.isNotEmpty) return value;
    } catch (_) {
      // Secure storage unavailable (e.g., unit tests) — use fallback below.
    }
    return _prefs.getString(fallbackKey) ?? '';
  }

  Future<void> _writeSecret(
      String secureKey, String fallbackKey, String value) async {
    try {
      if (value.isEmpty) {
        await _secureStorage.delete(key: secureKey);
      } else {
        await _secureStorage.write(key: secureKey, value: value);
      }
      await _prefs.remove(fallbackKey);
    } catch (_) {
      // Fall back to app-private SharedPreferences so the app still works.
      if (value.isEmpty) {
        await _prefs.remove(fallbackKey);
      } else {
        await _prefs.setString(fallbackKey, value);
      }
    }
  }
}
