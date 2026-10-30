import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../core/constants.dart';
import '../../core/state/netra_state.dart';
import '../widgets/chat_bubbles.dart';
import '../widgets/glowing_orb.dart';

class MobileAssistantScreen extends ConsumerStatefulWidget {
  final Future<void> Function() onToggleListen;
  final VoidCallback onStop;
  final Future<void> Function(String text) onSendText;
  final Function(String newUrl) onUpdateBackendUrl;
  final String currentBackendUrl;

  const MobileAssistantScreen({
    super.key,
    required this.onToggleListen,
    required this.onStop,
    required this.onSendText,
    required this.onUpdateBackendUrl,
    required this.currentBackendUrl,
  });

  @override
  ConsumerState<MobileAssistantScreen> createState() =>
      _MobileAssistantScreenState();
}

class _MobileAssistantScreenState extends ConsumerState<MobileAssistantScreen> {
  final ScrollController _scrollController = ScrollController();
  final TextEditingController _textController = TextEditingController();

  final List<String> _quickChips = [
    'Open VS Code',
    'Open Chrome',
    'Search latest AI news',
    'What tools are available?',
  ];

  void _scrollToBottom() {
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (_scrollController.hasClients) {
        _scrollController.animateTo(
          _scrollController.position.maxScrollExtent,
          duration: const Duration(milliseconds: 300),
          curve: Curves.easeOut,
        );
      }
    });
  }

  void _triggerHaptic() {
    HapticFeedback.mediumImpact();
  }

  void _showSettingsDialog() {
    final controller = TextEditingController(text: widget.currentBackendUrl);
    showDialog(
      context: context,
      builder: (context) => AlertDialog(
        backgroundColor: NetraConstants.surfaceCard,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(16),
          side: const BorderSide(color: NetraConstants.surfaceCardBorder),
        ),
        title: const Text(
          'NETRA Server Settings',
          style: TextStyle(color: Colors.white, fontSize: 18),
        ),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const Text(
              'Spring Boot Daemon URL:',
              style: TextStyle(color: Colors.white70, fontSize: 13),
            ),
            const SizedBox(height: 8),
            TextField(
              controller: controller,
              style: const TextStyle(color: Colors.white),
              decoration: InputDecoration(
                filled: true,
                fillColor: NetraConstants.backgroundObsidian,
                hintText: 'http://192.168.1.xxx:8080',
                hintStyle: TextStyle(color: Colors.white.withOpacity(0.3)),
                border: OutlineInputBorder(
                  borderRadius: BorderRadius.circular(8),
                  borderSide: const BorderSide(color: NetraConstants.surfaceCardBorder),
                ),
              ),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context),
            child: const Text('Cancel', style: TextStyle(color: Colors.white60)),
          ),
          ElevatedButton(
            style: ElevatedButton.styleFrom(
              backgroundColor: NetraConstants.accentCyan,
              foregroundColor: Colors.black,
            ),
            onPressed: () {
              widget.onUpdateBackendUrl(controller.text.trim());
              Navigator.pop(context);
            },
            child: const Text('Save'),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(netraStateProvider);

    ref.listen(netraStateProvider, (prev, next) {
      if (next.messages.length != (prev?.messages.length ?? 0)) {
        _scrollToBottom();
      }
    });

    return Scaffold(
      backgroundColor: NetraConstants.backgroundObsidian,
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
                color: state.isConnected
                    ? NetraConstants.accentGreen
                    : NetraConstants.accentAmber,
                boxShadow: [
                  BoxShadow(
                    color: state.isConnected
                        ? NetraConstants.accentGreen.withOpacity(0.6)
                        : NetraConstants.accentAmber.withOpacity(0.6),
                    blurRadius: 6,
                  ),
                ],
              ),
            ),
            const SizedBox(width: 8),
            Text(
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
                state.isConnected ? 'DAEMON READY' : 'STANDALONE',
                style: TextStyle(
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
            icon: const Icon(Icons.settings_outlined, color: Colors.white70),
            onPressed: _showSettingsDialog,
          ),
        ],
      ),
      body: SafeArea(
        child: Column(
          children: [
            // Conversation Transcript
            Expanded(
              child: ChatBubblesView(
                messages: state.messages,
                scrollController: _scrollController,
              ),
            ),

            // Quick Prompt Chips
            SizedBox(
              height: 40,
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
                    label: Text(
                      prompt,
                      style: const TextStyle(fontSize: 12, color: Colors.white70),
                    ),
                    onPressed: () {
                      _triggerHaptic();
                      widget.onSendText(prompt);
                    },
                  );
                },
              ),
            ),

            const SizedBox(height: 16),

            // Center Dynamic Glowing Voice Orb
            GlowingOrb(
              mode: state.mode,
              amplitude: state.audioAmplitude,
              size: 150,
              onTap: () {
                _triggerHaptic();
                widget.onToggleListen();
              },
            ),

            const SizedBox(height: 8),

            // Mode Label
            Text(
              state.mode.label,
              style: TextStyle(
                fontSize: 14,
                fontWeight: FontWeight.w500,
                color: _getLabelColor(state.mode),
                letterSpacing: 0.8,
              ),
            ),

            const SizedBox(height: 16),

            // Bottom Input Bar
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
              child: Row(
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
                        style: const TextStyle(color: Colors.white),
                        decoration: InputDecoration(
                          hintText: 'Message NETRA...',
                          hintStyle: TextStyle(
                            color: Colors.white.withOpacity(0.35),
                          ),
                          border: InputBorder.none,
                          contentPadding: const EdgeInsets.symmetric(
                            horizontal: 20,
                            vertical: 12,
                          ),
                        ),
                        onSubmitted: (text) {
                          if (text.trim().isNotEmpty) {
                            _triggerHaptic();
                            widget.onSendText(text.trim());
                            _textController.clear();
                          }
                        },
                      ),
                    ),
                  ),
                  const SizedBox(width: 8),
                  Container(
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      gradient: const LinearGradient(
                        colors: [
                          NetraConstants.accentCyan,
                          NetraConstants.accentIndigo,
                        ],
                      ),
                    ),
                    child: IconButton(
                      icon: const Icon(Icons.send_rounded, color: Colors.white),
                      onPressed: () {
                        final text = _textController.text.trim();
                        if (text.isNotEmpty) {
                          _triggerHaptic();
                          widget.onSendText(text);
                          _textController.clear();
                        }
                      },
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
