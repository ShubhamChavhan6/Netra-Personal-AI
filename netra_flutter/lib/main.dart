// The desktop integrations rely on the plugin authors' legacy compatibility
// layer; mobile builds never invoke these code paths.
// ignore_for_file: deprecated_member_use

import 'dart:async';
import 'dart:io';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:hotkey_manager/hotkey_manager.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:tray_manager/tray_manager.dart';
import 'package:window_manager/window_manager.dart';

import 'core/constants.dart';
import 'core/models/app_settings.dart';
import 'core/state/netra_state.dart';
import 'services/api_service.dart';
import 'services/assistant_service.dart';
import 'services/audio_service.dart';
import 'services/gemini_service.dart';
import 'services/groq_service.dart';
import 'services/settings_store.dart';
import 'services/tts_service.dart';
import 'ui/mobile/mobile_assistant_screen.dart';
import 'ui/onboarding/onboarding_screen.dart';
import 'ui/windows/floating_capsule_window.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();

  SystemChrome.setSystemUIOverlayStyle(
    const SystemUiOverlayStyle(
      statusBarColor: Colors.transparent,
      statusBarIconBrightness: Brightness.light,
      systemNavigationBarColor: NetraConstants.backgroundObsidian,
      systemNavigationBarIconBrightness: Brightness.light,
    ),
  );

  // Desktop Windows Initialization
  if (Platform.isWindows) {
    await windowManager.ensureInitialized();
    await hotKeyManager.unregisterAll();
    try {
      await trayManager.setIcon('assets/icons/app_icon.ico');
    } catch (_) {
      // Tray icon asset is optional in development builds.
    }

    const windowOptions = WindowOptions(
      size: Size(NetraConstants.capsuleWidth, NetraConstants.capsuleHeight),
      center: false,
      backgroundColor: Colors.transparent,
      skipTaskbar: true,
      titleBarStyle: TitleBarStyle.hidden,
      alwaysOnTop: true,
    );

    await windowManager.waitUntilReadyToShow(windowOptions, () async {
      await windowManager.setAsFrameless();
      await windowManager.setBackgroundColor(Colors.transparent);
      await windowManager.setAlwaysOnTop(true);
      await windowManager.show();
      await windowManager.focus();
    });
  }

  final prefs = await SharedPreferences.getInstance();
  final store = SettingsStore(prefs);
  final initialSettings = await store.load();

  runApp(
    ProviderScope(
      child: NetraRoot(
        store: store,
        initialSettings: initialSettings,
      ),
    ),
  );
}

class NetraRoot extends ConsumerStatefulWidget {
  final SettingsStore store;
  final AppSettings initialSettings;

  const NetraRoot({
    super.key,
    required this.store,
    required this.initialSettings,
  });

  @override
  ConsumerState<NetraRoot> createState() => _NetraRootState();
}

class _NetraRootState extends ConsumerState<NetraRoot>
    with WidgetsBindingObserver, TrayListener {
  late AppSettings _settings;
  late final AssistantService _assistant;
  late final AudioService _audio;
  late final TtsService _tts;

  Timer? _healthTimer;
  int _generation = 0;
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _settings = widget.initialSettings;

    // Windows desktop and builds with a build-time backend proxy can start
    // immediately against the daemon without blocking on onboarding. On a
    // phone there is no local daemon to reach, so keep onboarding visible on
    // first launch until the user configures a key or explicitly skips setup.
    if (!_settings.onboarded) {
      final hasBuildProxy = NetraConstants.envBackendUrl.trim().isNotEmpty;
      final backendUrl = _settings.backendUrl.isEmpty
          ? SettingsStore.defaultBackendUrlForPlatform()
          : _settings.backendUrl;
      if (Platform.isWindows || hasBuildProxy) {
        _settings = _settings.copyWith(
          mode: AssistantBackendMode.daemon,
          backendUrl: backendUrl,
          onboarded: true,
        );
        widget.store.save(_settings);
      } else {
        _settings = _settings.copyWith(backendUrl: backendUrl);
      }
    }

    _assistant = AssistantService(settings: _settings);
    _audio = AudioService();
    _tts = TtsService();

    _setupAudioListeners();
    _setupTtsListeners();

    if (_settings.onboarded) {
      _checkHealth();
      _startHealthTimer();
    }
    if (Platform.isWindows) {
      _setupWindowsDesktop();
    }
  }

  void _setupAudioListeners() {
    _audio.onAmplitudeChanged = (amp) {
      if (!mounted) return;
      ref.read(audioAmplitudeProvider.notifier).setAmplitude(amp);
    };
  }

  void _setupTtsListeners() {
    _tts.onStart = () {
      if (!mounted) return;
      ref.read(netraStateProvider.notifier).setMode(AssistantMode.speaking);
    };
    _tts.onCompletion = () {
      if (!mounted) return;
      final notifier = ref.read(netraStateProvider.notifier);
      final current = ref.read(netraStateProvider).mode;
      if (current == AssistantMode.speaking) {
        notifier.setMode(AssistantMode.idle);
      }
    };
    _tts.onError = (err) {
      if (!mounted) return;
      ref.read(netraStateProvider.notifier).setError('Speech error: $err');
    };
  }

  Future<void> _setupWindowsDesktop() async {
    try {
      final bounds = await windowManager.getBounds();
      await windowManager.setPosition(
        Offset(
          bounds.width - NetraConstants.capsuleWidth - NetraConstants.capsuleMarginOffset,
          bounds.height -
              NetraConstants.capsuleHeight -
              NetraConstants.capsuleMarginOffset -
              48,
        ),
      );

      final hotKey = HotKey(
        key: PhysicalKeyboardKey.space,
        modifiers: [HotKeyModifier.control, HotKeyModifier.alt],
        scope: HotKeyScope.system,
      );

      await hotKeyManager.register(
        hotKey,
        keyDownHandler: (key) {
          toggleListening();
        },
      );

      trayManager.addListener(this);
      if (await File('assets/icons/app_icon.ico').exists()) {
        await trayManager.setIcon('assets/icons/app_icon.ico');
      }
      final menu = Menu(
        items: [
          MenuItem(label: 'Activate NETRA', onClick: (_) => toggleListening()),
          MenuItem(label: 'Stop Voice', onClick: (_) => stopAll()),
          MenuItem.separator(),
          MenuItem(label: 'Exit', onClick: (_) => exit(0)),
        ],
      );
      await trayManager.setContextMenu(menu);
    } catch (_) {
      // Desktop-only polish; never crash the assistant if it fails.
    }
  }

  Future<void> _saveSettings(AppSettings newSettings) async {
    final previous = _settings;
    await widget.store.save(newSettings);
    final connectionChanged = previous.mode != newSettings.mode ||
        previous.backendUrl != newSettings.backendUrl;
    _assistant.updateSettings(newSettings);
    if (!mounted) return;
    setState(() => _settings = newSettings);

    if (previous.onboarded && connectionChanged) {
      _generation++;
      _busy = false;
      await _audio.cancelRecording();
      await _tts.stop();
      await _assistant.clearHistory();
      ref.read(audioAmplitudeProvider.notifier).setAmplitude(0.0);
      if (mounted) {
        ref.read(netraStateProvider.notifier).clearMessages();
        ref.read(netraStateProvider.notifier).setMode(AssistantMode.idle);
      }
    }
    if (newSettings.onboarded) {
      _checkHealth();
      _startHealthTimer();
    }
  }

  void _startHealthTimer() {
    _healthTimer?.cancel();
    if (_settings.mode != AssistantBackendMode.daemon) return;
    _healthTimer = Timer.periodic(
      const Duration(seconds: 20),
      (_) => _checkHealth(),
    );
  }

  Future<void> _checkHealth() async {
    final ok = await _assistant.checkHealth();
    if (!mounted) return;
    ref.read(netraStateProvider.notifier).setConnected(ok);
  }

  Future<void> toggleListening() async {
    final notifier = ref.read(netraStateProvider.notifier);
    final currentState = ref.read(netraStateProvider);

    if (!_settings.isConfigured) {
      notifier.setError(
          'Finish NETRA setup in Settings first. Open Settings and add your Gemini API key.');
      return;
    }

    if (_settings.mode == AssistantBackendMode.direct &&
        !_settings.hasGroqKey) {
      notifier.setError(
          'Voice input needs a Groq API key. Open Settings and add one, or type your message below.');
      return;
    }

    if (currentState.mode == AssistantMode.listening) {
      // User tapped to finish speaking manually.
      final audioPath = await _audio.stopRecording();
      if (audioPath != null) {
        await _processAudioSnippet(audioPath);
      } else {
        notifier.setMode(AssistantMode.idle);
      }
      return;
    }

    if (currentState.mode == AssistantMode.speaking ||
        currentState.mode == AssistantMode.thinking) {
      await stopAll();
      return;
    }

    try {
      notifier.clearError();
      notifier.setMode(AssistantMode.listening);
      await _audio.startRecording(
        onSpeechComplete: (path) {
          _processAudioSnippet(path);
        },
        onNoSpeech: () {
          if (!mounted) return;
          if (ref.read(netraStateProvider).mode == AssistantMode.listening) {
            ref.read(netraStateProvider.notifier).setError(
                  "I didn't hear anything. Tap the orb and try again.",
                );
          }
        },
      );
    } catch (e) {
      notifier.setError(_friendlyError(e));
    }
  }

  Future<void> _processAudioSnippet(String audioPath) async {
    if (_busy) {
      await AudioService.deleteFile(audioPath);
      return;
    }
    _busy = true;
    final generation = ++_generation;
    final notifier = ref.read(netraStateProvider.notifier);
    notifier.setMode(AssistantMode.thinking);

    try {
      final sw = Stopwatch()..start();
      final prompt = await _assistant.transcribeAudio(audioPath);
      final sttMs = sw.elapsedMilliseconds;
      await AudioService.deleteFile(audioPath);
      if (!mounted || generation != _generation) return;

      final trimmed = prompt.trim();
      if (trimmed.isEmpty) {
        notifier.setError(
          'I could not make out any speech. Tap the orb and try again.',
        );
        return;
      }
      notifier.addMessage(trimmed, isUser: true);
      await _sendAndSpeak(trimmed, generation);
      debugPrint('[Latency] Mobile turn: STT=${sttMs}ms, Total=${sw.elapsedMilliseconds}ms');
    } catch (e) {
      await AudioService.deleteFile(audioPath);
      if (!mounted || generation != _generation) return;
      notifier.setError(_friendlyError(e));
    } finally {
      if (generation == _generation) {
        _busy = false;
      }
    }
  }

  Future<void> handleSendText(String text) async {
    final trimmed = text.trim();
    if (trimmed.isEmpty) return;
    final notifier = ref.read(netraStateProvider.notifier);
    final currentMode = ref.read(netraStateProvider).mode;
    if (currentMode == AssistantMode.thinking) return;

    final generation = ++_generation;
    _busy = true;
    if (currentMode == AssistantMode.listening) {
      await _audio.cancelRecording();
    }
    if (currentMode == AssistantMode.speaking || _tts.isSpeaking) {
      await _tts.stop();
    }

    notifier.clearError();
    notifier.addMessage(trimmed, isUser: true);
    notifier.setMode(AssistantMode.thinking);

    try {
      await _sendAndSpeak(trimmed, generation);
    } catch (e) {
      if (mounted && generation == _generation) {
        notifier.setError(_friendlyError(e));
      }
    } finally {
      if (generation == _generation) {
        _busy = false;
      }
    }
  }

  Future<void> _sendAndSpeak(String text, int generation) async {
    final notifier = ref.read(netraStateProvider.notifier);
    final reply = await _assistant.sendMessage(text);
    if (!mounted || generation != _generation) return;
    notifier.addMessage(reply, isUser: false);
    notifier.setMode(AssistantMode.speaking);
    await _tts.speak(reply);
  }

  Future<void> stopAll() async {
    _generation++;
    _busy = false;
    await _audio.cancelRecording();
    await _tts.stop();
    if (_settings.mode == AssistantBackendMode.daemon) {
      await _assistant.api.stopVoice();
    }
    if (!mounted) return;
    ref.read(netraStateProvider.notifier).setMode(AssistantMode.idle);
  }

  Future<void> clearChat() async {
    _generation++;
    _busy = false;
    await stopAll();
    await _assistant.clearHistory();
    if (!mounted) return;
    final notifier = ref.read(netraStateProvider.notifier);
    notifier.clearMessages();
    notifier.clearError();
  }

  String _friendlyError(Object error) {
    if (error is ApiException) return error.message;
    if (error is GeminiException) return error.message;
    if (error is GroqException) return error.message;
    if (error is AssistantException) return error.message;
    if (error is AudioPermissionException) return error.message;
    final text = error.toString();
    if (text.startsWith('Exception: ')) {
      return text.substring('Exception: '.length);
    }
    return text.isEmpty ? 'Something went wrong. Please try again.' : text;
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.paused) {
      _generation++;
      _busy = false;
      _audio.cancelRecording();
      _tts.stop();
      if (mounted) {
        ref.read(netraStateProvider.notifier).setMode(AssistantMode.idle);
      }
    } else if (state == AppLifecycleState.resumed && _settings.onboarded) {
      _checkHealth();
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _healthTimer?.cancel();
    if (Platform.isWindows) {
      trayManager.removeListener(this);
      hotKeyManager.unregisterAll();
    }
    _audio.dispose();
    _tts.dispose();
    _assistant.dispose();
    super.dispose();
  }

  ThemeData _buildTheme() {
    return ThemeData.dark().copyWith(
      scaffoldBackgroundColor: NetraConstants.backgroundObsidian,
      colorScheme: const ColorScheme.dark(
        primary: NetraConstants.accentCyan,
        secondary: NetraConstants.accentIndigo,
        surface: NetraConstants.surfaceCard,
      ),
      snackBarTheme: const SnackBarThemeData(
        behavior: SnackBarBehavior.floating,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final Widget home;
    if (!_settings.onboarded) {
      home = OnboardingScreen(
        initialSettings: _settings,
        onSave: _saveSettings,
      );
    } else if (Platform.isWindows) {
      home = FloatingCapsuleWindow(
        onToggleListen: toggleListening,
        onStop: stopAll,
      );
    } else {
      home = MobileAssistantScreen(
        onToggleListen: toggleListening,
        onStop: stopAll,
        onSendText: handleSendText,
        onClearChat: clearChat,
        settings: _settings,
        onSaveSettings: _saveSettings,
      );
    }

    return MaterialApp(
      title: 'NETRA',
      debugShowCheckedModeBanner: false,
      theme: _buildTheme(),
      home: home,
    );
  }
}

