import 'dart:io';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:hotkey_manager/hotkey_manager.dart';
import 'package:tray_manager/tray_manager.dart';
import 'package:window_manager/window_manager.dart';

import 'core/constants.dart';
import 'core/state/netra_state.dart';
import 'services/api_service.dart';
import 'services/audio_service.dart';
import 'services/groq_service.dart';
import 'services/tts_service.dart';
import 'ui/mobile/mobile_assistant_screen.dart';
import 'ui/windows/floating_capsule_window.dart';

void main() async {
  WidgetsFlutterBinding.ensureInitialized();

  // Desktop Windows Initialization
  if (Platform.isWindows) {
    await windowManager.ensureInitialized();
    await hotKeyManager.unregisterAll();

    final windowOptions = const WindowOptions(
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

  runApp(
    const ProviderScope(
      child: NetraApp(),
    ),
  );
}

class NetraApp extends ConsumerStatefulWidget {
  const NetraApp({super.key});

  @override
  ConsumerState<NetraApp> createState() => _NetraAppState();
}

class _NetraAppState extends ConsumerState<NetraApp> with TrayListener {
  late final ApiService _apiService;
  late final AudioService _audioService;
  late final GroqService _groqService;
  late final TtsService _ttsService;

  @override
  void initState() {
    super.initState();
    _apiService = ApiService();
    _audioService = AudioService();
    _groqService = GroqService();
    _ttsService = TtsService();

    _setupAudioListeners();
    _setupTtsListeners();
    _checkDaemonHealth();

    if (Platform.isWindows) {
      _setupWindowsDesktop();
    }
  }

  void _setupAudioListeners() {
    _audioService.onAmplitudeChanged = (amp) {
      ref.read(netraStateProvider.notifier).setAudioAmplitude(amp);
    };
  }

  void _setupTtsListeners() {
    _ttsService.onStart = () {
      ref.read(netraStateProvider.notifier).setMode(AssistantMode.speaking);
    };
    _ttsService.onCompletion = () {
      ref.read(netraStateProvider.notifier).setMode(AssistantMode.idle);
    };
    _ttsService.onError = (err) {
      ref.read(netraStateProvider.notifier).setError(err);
    };
  }

  Future<void> _checkDaemonHealth() async {
    final isOnline = await _apiService.checkHealth();
    ref.read(netraStateProvider.notifier).setConnected(isOnline);
  }

  Future<void> _setupWindowsDesktop() async {
    // 1. Position window at bottom right corner above taskbar
    final primaryDisplay = await windowManager.getBounds();
    // Default fallback anchor
    await windowManager.setPosition(
      Offset(
        primaryDisplay.width - NetraConstants.capsuleWidth - NetraConstants.capsuleMarginOffset,
        primaryDisplay.height - NetraConstants.capsuleHeight - NetraConstants.capsuleMarginOffset - 48,
      ),
    );

    // 2. Global Hotkey: Ctrl + Alt + Space to summon NETRA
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

    // 3. System Tray Menu
    trayManager.addListener(this);
    await trayManager.setIcon('assets/icons/app_icon.ico');
    final menu = Menu(
      items: [
        MenuItem(label: 'Activate NETRA', onClick: (_) => toggleListening()),
        MenuItem(label: 'Stop Voice', onClick: (_) => stopAll()),
        MenuItem.separator(),
        MenuItem(label: 'Exit', onClick: (_) => exit(0)),
      ],
    );
    await trayManager.setContextMenu(menu);
  }

  Future<void> toggleListening() async {
    final notifier = ref.read(netraStateProvider.notifier);
    final currentState = ref.read(netraStateProvider);

    if (currentState.mode == AssistantMode.listening) {
      // User tapped or pressed hotkey to end speech
      final audioPath = await _audioService.stopRecording();
      if (audioPath != null) {
        await _processAudioSnippet(audioPath);
      }
    } else if (currentState.mode == AssistantMode.speaking) {
      await stopAll();
    } else {
      // Start listening
      try {
        notifier.setMode(AssistantMode.listening);
        await _audioService.startRecording(
          enableSilenceDetection: true,
          onSilenceDetected: (recordedPath) async {
            await _processAudioSnippet(recordedPath);
          },
        );
      } catch (e) {
        notifier.setError('Could not start microphone: $e');
      }
    }
  }

  Future<void> _processAudioSnippet(String audioPath) async {
    final notifier = ref.read(netraStateProvider.notifier);
    notifier.setMode(AssistantMode.thinking);

    try {
      // 1. Transcribe audio snippet
      final prompt = await _groqService.transcribeAudioFile(audioPath);
      if (prompt.trim().isEmpty) {
        notifier.setMode(AssistantMode.idle);
        return;
      }

      notifier.addMessage(prompt, isUser: true);

      // 2. Send prompt to NETRA Spring Boot Daemon
      final reply = await _apiService.sendChatMessage(prompt);
      notifier.addMessage(reply, isUser: false);

      // 3. Vocalize response on device speakers
      await _ttsService.speak(reply);
    } catch (e) {
      notifier.setError('NETRA processing error: $e');
    }
  }

  Future<void> handleSendText(String text) async {
    final notifier = ref.read(netraStateProvider.notifier);
    notifier.addMessage(text, isUser: true);
    notifier.setMode(AssistantMode.thinking);

    try {
      final reply = await _apiService.sendChatMessage(text);
      notifier.addMessage(reply, isUser: false);
      await _ttsService.speak(reply);
    } catch (e) {
      notifier.setError('Communication error: $e');
    }
  }

  Future<void> stopAll() async {
    await _audioService.stopRecording();
    await _ttsService.stop();
    await _apiService.stopVoice();
    ref.read(netraStateProvider.notifier).setMode(AssistantMode.idle);
  }

  @override
  void dispose() {
    if (Platform.isWindows) {
      trayManager.removeListener(this);
      hotKeyManager.unregisterAll();
    }
    _audioService.dispose();
    _ttsService.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'NETRA',
      debugShowCheckedModeBanner: false,
      theme: ThemeData.dark().copyWith(
        scaffoldBackgroundColor: NetraConstants.backgroundObsidian,
        colorScheme: const ColorScheme.dark(
          primary: NetraConstants.accentCyan,
          secondary: NetraConstants.accentIndigo,
          surface: NetraConstants.surfaceCard,
        ),
      ),
      home: Platform.isWindows
          ? FloatingCapsuleWindow(
              onToggleListen: toggleListening,
              onStop: stopAll,
            )
          : MobileAssistantScreen(
              currentBackendUrl: _apiService.baseUrl,
              onToggleListen: toggleListening,
              onStop: stopAll,
              onSendText: handleSendText,
              onUpdateBackendUrl: (newUrl) {
                _apiService.setBaseUrl(newUrl);
                _checkDaemonHealth();
              },
            ),
    );
  }
}
