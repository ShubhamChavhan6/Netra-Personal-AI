import 'package:flutter_test/flutter_test.dart';
import 'package:netra_flutter/core/constants.dart';
import 'package:netra_flutter/core/models/app_settings.dart';
import 'package:netra_flutter/services/settings_store.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  setUp(() {
    SharedPreferences.setMockInitialValues({});
  });

  test('AppSettings defaults and validation flags', () {
    const settings = AppSettings();
    expect(settings.mode, AssistantBackendMode.direct);
    expect(settings.geminiModel, NetraConstants.defaultGeminiModel);
    expect(settings.hasGeminiKey, isFalse);
    expect(settings.isConfigured, isFalse);
    expect(settings.onboarded, isFalse);

    const withKey = AppSettings(geminiApiKey: 'AIza-test');
    expect(withKey.isConfigured, isTrue);

    const daemon = AppSettings(
      mode: AssistantBackendMode.daemon,
      backendUrl: 'http://192.168.1.5:8080',
    );
    expect(daemon.isConfigured, isTrue);

    const daemonNoUrl = AppSettings(mode: AssistantBackendMode.daemon);
    expect(daemonNoUrl.isConfigured, isFalse);
  });

  test('AppSettings copyWith and equality', () {
    const original = AppSettings(
      geminiApiKey: 'key',
      mode: AssistantBackendMode.direct,
    );
    final updated = original.copyWith(onboarded: true);
    expect(updated.onboarded, isTrue);
    expect(updated.geminiApiKey, 'key');
    expect(updated == original, isFalse);

    final same = original.copyWith();
    expect(same, original);
    expect(same.hashCode, original.hashCode);
  });

  test('AssistantBackendMode storage conversion is stable', () {
    expect(AssistantBackendMode.direct.storageValue, 'direct');
    expect(AssistantBackendMode.daemon.storageValue, 'daemon');
    expect(
      AssistantBackendModeExt.fromString('daemon'),
      AssistantBackendMode.daemon,
    );
    expect(
      AssistantBackendModeExt.fromString(null),
      AssistantBackendMode.direct,
    );
    expect(
      AssistantBackendModeExt.fromString('unknown'),
      AssistantBackendMode.direct,
    );
  });

  test('SettingsStore loads defaults, then round-trips saved settings',
      () async {
    final prefs = await SharedPreferences.getInstance();
    final store = SettingsStore(prefs);

    final defaults = await store.load();
    expect(defaults.mode, AssistantBackendMode.direct);
    expect(defaults.backendUrl, SettingsStore.defaultBackendUrlForPlatform());
    expect(defaults.geminiModel, NetraConstants.defaultGeminiModel);
    expect(defaults.geminiApiKey, isEmpty);
    expect(defaults.groqApiKey, isEmpty);
    expect(defaults.onboarded, isFalse);

    const saved = AppSettings(
      mode: AssistantBackendMode.daemon,
      backendUrl: 'http://192.168.1.20:8080',
      geminiApiKey: 'AIza-secret',
      geminiModel: 'gemini-flash-latest',
      groqApiKey: 'gsk-secret',
      onboarded: true,
    );
    await store.save(saved);

    // Non-sensitive preferences are stored in SharedPreferences.
    expect(prefs.getString('netra_mode'), 'daemon');
    expect(prefs.getString('netra_backend_url'), 'http://192.168.1.20:8080');
    expect(prefs.getBool('netra_onboarded'), isTrue);

    final reloaded = await store.load();
    expect(reloaded, saved);
  });
}
