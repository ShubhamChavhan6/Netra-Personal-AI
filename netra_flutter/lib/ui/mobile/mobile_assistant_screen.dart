import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../core/constants.dart';
import '../../core/models/app_settings.dart';
import '../../core/state/netra_state.dart';
import '../settings/settings_sheet.dart';
import '../widgets/chat_bubbles.dart';
import '../widgets/glowing_orb.dart';

class MobileAssistantScreen extends ConsumerStatefulWidget {
  final Future<void> Function() onToggleListen;
  final VoidCallback onStop;
  final Future<void> Function(String text) onSendText;
  final Future<void> Function() onClearChat;
  final AppSettings settings;
  final Future<void> Function(AppSettings settings) onSaveSettings;

  const MobileAssistantScreen({
    super.key,
    required this.onToggleListen,
    required this.onStop,
    required this.onSendText,
    required this.onClearChat,
    required this.settings,
    required this.onSaveSettings,
  });

  @override
  ConsumerState<MobileAssistantScreen> createState() =>
      _MobileAssistantScreenState();
}

class _MobileAssistantScreenState extends ConsumerState<MobileAssistantScreen> {
  final ScrollController _scrollController = ScrollController();
  final TextEditingController _textController = TextEditingController();

  static const List<String> _daemonQuickChips = [
    'Open VS Code',
    'Open Chrome',
    'Search latest AI news',
    'What tools are available?',
  ];

  static const List<String> _directQuickChips = [
    'What can you do?',
    'Plan my day',
    'Explain a concept simply',
    'Draft a quick email',
  ];

  List<String> get _quickChips => widget.settings.mode == AssistantBackendMode.daemon
      ? _daemonQuickChips
      : _directQuickChips;

  @override
  void dispose() {
    _scrollController.dispose();
    _textController.dispose();
    super.dispose();
  }

  void _scrollToBottom() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (_scrollController.hasClients) {
        _scrollController.animateTo(
          _scrollController.position.maxScrollExtent,
          duration: const Duration(milliseconds: 250),
          curve: Curves.easeOut,
        );
      }
    });
  }

  void _triggerHaptic() {
    HapticFeedback.mediumImpact();
  }

  Future<void> _openSettings() async {
    await showNetraSettingsSheet(
      context,
      settings: widget.settings,
      onSave: widget.onSaveSettings,
    );
  }

  Future<void> _confirmClearChat() async {
    final shouldClear = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        backgroundColor: NetraConstants.surfaceCard,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(16),
          side: const BorderSide(color: NetraConstants.surfaceCardBorder),
        ),
        title: const Text(
          'Clear conversation?',
          style: TextStyle(color: Colors.white, fontSize: 18),
        ),
        content: const Text(
          'This removes the visible chat and NETRA\'s short-term memory.',
          style: TextStyle(color: Colors.white70, fontSize: 13),
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(dialogContext, false),
            child: const Text('Cancel', style: TextStyle(color: Colors.white60)),
          ),
          ElevatedButton(
            style: ElevatedButton.styleFrom(
              backgroundColor: NetraConstants.accentRed,
              foregroundColor: Colors.white,
            ),
            onPressed: () => Navigator.pop(dialogContext, true),
            child: const Text('Clear'),
          ),
        ],
      ),
    );
    if (shouldClear == true) {
      await widget.onClearChat();
    }
  }

  void _sendFromInput() {
    final text = _textController.text.trim();
    if (text.isEmpty) return;
    final mode = ref.read(netraStateProvider).mode;
    if (mode == AssistantMode.thinking) return;
    _triggerHaptic();
    _textController.clear();
    widget.onSendText(text);
  }

  String _badgeLabel(NetraState state) {
    if (widget.settings.mode == AssistantBackendMode.direct) {
      return widget.settings.hasGeminiKey ? 'CLOUD READY' : 'SETUP NEEDED';
    }
    return state.isConnected ? 'DAEMON READY' : 'DAEMON OFFLINE';
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(netraStateProvider);

    ref.listen<NetraState>(netraStateProvider, (prev, next) {
      if (next.messages.length != (prev?.messages.length ?? 0)) {
        _scrollToBottom();
      }
      if (next.lastError != null && next.lastError != prev?.lastError) {
        final messenger = ScaffoldMessenger.maybeOf(context);
        messenger?.hideCurrentSnackBar();
        messenger?.showSnackBar(
          SnackBar(
            content: Text(next.lastError!),
            backgroundColor: const Color(0xFF7F1D1D),
            behavior: SnackBarBehavior.floating,
            duration: const Duration(seconds: 4),
          ),
        );
        ref.read(netraStateProvider.notifier).clearError();
      }
    });

    final keyboardVisible = MediaQuery.of(context).viewInsets.bottom > 0;
    final orbSize = keyboardVisible ? 88.0 : 136.0;
    final connected = state.isConnected;
    final directNeedsSetup =
        widget.settings.mode == AssistantBackendMode.direct &&
            !widget.settings.hasGeminiKey;

    return Scaffold(
      backgroundColor: NetraConstants.backgroundObsidian,
      resizeToAvoidBottomInset: true,
      appBar: AppBar(
        backgroundColor: NetraConstants.backgroundObsidian,
        elevation: 0,
        centerTitle: false,
        title: Row(
          children: [
            Container(
              width: 10,
              height: 10,
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                color:
                    connected ? NetraConstants.accentGreen : NetraConstants.accentAmber,
                boxShadow: [
                  BoxShadow(
                    color: (connected
                            ? NetraConstants.accentGreen
                            : NetraConstants.accentAmber)
                        .withValues(alpha: 0.55),
                    blurRadius: 6,
                  ),
                ],
              ),
            ),
            const SizedBox(width: 8),
            const Text(
              'NETRA',
              style: TextStyle(
                fontSize: 18,
                fontWeight: FontWeight.w700,
                color: Colors.white,
                letterSpacing: 1.5,
              ),
            ),
            const SizedBox(width: 8),
            Container(
              padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
              decoration: BoxDecoration(
                color: NetraConstants.surfaceCardBorder,
                borderRadius: BorderRadius.circular(4),
              ),
              child: Text(
                _badgeLabel(state),
                style: const TextStyle(
                  fontSize: 9,
                  fontWeight: FontWeight.w600,
                  color: Colors.white70,
                ),
              ),
            ),
          ],
        ),
        actions: [
          IconButton(
            tooltip: 'Clear chat',
            icon: const Icon(Icons.delete_sweep_outlined, color: Colors.white70),
            onPressed: state.messages.isEmpty ? null : _confirmClearChat,
          ),
          IconButton(
            tooltip: 'Settings',
            icon: const Icon(Icons.settings_outlined, color: Colors.white70),
            onPressed: _openSettings,
          ),
        ],
      ),
      body: SafeArea(
        child: Column(
          children: [
            if (directNeedsSetup)
              _OfflineBanner(
                message: 'Add your Gemini API key to start chatting',
                onConfigure: _openSettings,
              )
            else if (widget.settings.mode == AssistantBackendMode.daemon &&
                !connected)
              _OfflineBanner(
                message: 'NETRA daemon is offline',
                onConfigure: _openSettings,
              ),

            // Conversation Transcript
            Expanded(
              child: ChatBubblesView(
                messages: state.messages,
                scrollController: _scrollController,
                emptyHint: directNeedsSetup
                    ? 'Open Settings to add your Gemini API key'
                    : widget.settings.mode == AssistantBackendMode.direct
                        ? 'Tap the orb or type a message to begin'
                        : 'Tap the orb or type a message — connected to your NETRA daemon',
              ),
            ),

            // Quick Prompt Chips (hidden while typing to save space)
            if (!keyboardVisible)
              SizedBox(
                height: 38,
                child: ListView.separated(
                  scrollDirection: Axis.horizontal,
                  padding: const EdgeInsets.symmetric(horizontal: 16),
                  itemCount: _quickChips.length,
                  separatorBuilder: (_, __) => const SizedBox(width: 8),
                  itemBuilder: (context, index) {
                    final prompt = _quickChips[index];
                    return ActionChip(
                      backgroundColor: NetraConstants.surfaceCard,
                      side: const BorderSide(
                        color: NetraConstants.surfaceCardBorder,
                      ),
                      visualDensity: VisualDensity.compact,
                      label: Text(
                        prompt,
                        style: const TextStyle(
                          fontSize: 12,
                          color: Colors.white70,
                        ),
                      ),
                      onPressed: state.mode == AssistantMode.thinking
                          ? null
                          : () {
                              _triggerHaptic();
                              widget.onSendText(prompt);
                            },
                    );
                  },
                ),
              ),

            SizedBox(height: keyboardVisible ? 6 : 10),

            // Center Dynamic Glowing Voice Orb — only this subtree listens to
            // the high-frequency amplitude stream.
            Consumer(
              builder: (context, ref, _) {
                final amplitude = ref.watch(audioAmplitudeProvider);
                return GlowingOrb(
                  mode: state.mode,
                  amplitude: amplitude,
                  size: orbSize,
                  onTap: () {
                    _triggerHaptic();
                    widget.onToggleListen();
                  },
                );
              },
            ),

            const SizedBox(height: 2),

            // Mode Label + Stop action
            Row(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                Text(
                  state.mode.label,
                  style: TextStyle(
                    fontSize: 13,
                    fontWeight: FontWeight.w500,
                    color: _getLabelColor(state.mode),
                    letterSpacing: 0.8,
                  ),
                ),
                if (state.mode != AssistantMode.idle) ...[
                  const SizedBox(width: 6),
                  TextButton.icon(
                    onPressed: () {
                      _triggerHaptic();
                      widget.onStop();
                    },
                    icon: const Icon(Icons.stop_circle_outlined, size: 16),
                    label: const Text('Stop', style: TextStyle(fontSize: 12)),
                    style: TextButton.styleFrom(
                      foregroundColor: NetraConstants.accentRed,
                      padding: const EdgeInsets.symmetric(horizontal: 8),
                      minimumSize: const Size(0, 30),
                      tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                    ),
                  ),
                ],
              ],
            ),

            SizedBox(height: keyboardVisible ? 4 : 10),

            // Bottom Input Bar
            Padding(
              padding: EdgeInsets.fromLTRB(
                16,
                0,
                16,
                keyboardVisible ? 4 : 8,
              ),
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.end,
                children: [
                  Expanded(
                    child: Container(
                      decoration: BoxDecoration(
                        color: NetraConstants.surfaceCard,
                        borderRadius: BorderRadius.circular(24),
                        border: Border.all(
                          color: NetraConstants.surfaceCardBorder,
                        ),
                      ),
                      child: TextField(
                        controller: _textController,
                        style: const TextStyle(color: Colors.white, fontSize: 14),
                        minLines: 1,
                        maxLines: 4,
                        textInputAction: TextInputAction.send,
                        onSubmitted: (_) => _sendFromInput(),
                        decoration: InputDecoration(
                          hintText: 'Message NETRA...',
                          hintStyle: TextStyle(
                            color: Colors.white.withValues(alpha: 0.35),
                          ),
                          border: InputBorder.none,
                          contentPadding: const EdgeInsets.symmetric(
                            horizontal: 20,
                            vertical: 12,
                          ),
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(width: 8),
                  Container(
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      gradient: LinearGradient(
                        colors: state.mode == AssistantMode.thinking
                            ? [Colors.white24, Colors.white12]
                            : const [
                                NetraConstants.accentCyan,
                                NetraConstants.accentIndigo,
                              ],
                      ),
                    ),
                    child: IconButton(
                      tooltip: 'Send',
                      icon: const Icon(Icons.send_rounded, color: Colors.white),
                      onPressed: state.mode == AssistantMode.thinking
                          ? null
                          : _sendFromInput,
                    ),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  Color _getLabelColor(AssistantMode mode) {
    switch (mode) {
      case AssistantMode.idle:
        return Colors.white54;
      case AssistantMode.listening:
        return NetraConstants.accentCyan;
      case AssistantMode.thinking:
        return NetraConstants.accentAmber;
      case AssistantMode.speaking:
        return NetraConstants.accentGreen;
    }
  }
}

class _OfflineBanner extends StatelessWidget {
  final String message;
  final VoidCallback onConfigure;

  const _OfflineBanner({
    required this.message,
    required this.onConfigure,
  });

  @override
  Widget build(BuildContext context) {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
      decoration: BoxDecoration(
        color: NetraConstants.accentAmber.withValues(alpha: 0.12),
        border: Border(
          bottom: BorderSide(
            color: NetraConstants.accentAmber.withValues(alpha: 0.25),
          ),
        ),
      ),
      child: Row(
        children: [
          const Icon(Icons.wifi_off_rounded,
              size: 16, color: NetraConstants.accentAmber),
          const SizedBox(width: 8),
          Expanded(
            child: Text(
              message,
              style: const TextStyle(fontSize: 12, color: Colors.white70),
            ),
          ),
          TextButton(
            onPressed: onConfigure,
            style: TextButton.styleFrom(
              foregroundColor: NetraConstants.accentCyan,
              padding: const EdgeInsets.symmetric(horizontal: 8),
              minimumSize: const Size(0, 30),
              tapTargetSize: MaterialTapTargetSize.shrinkWrap,
            ),
            child: const Text('Configure', style: TextStyle(fontSize: 12)),
          ),
        ],
      ),
    );
  }
}

