import 'package:material_ui/material_ui.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import '../../core/constants.dart';
import '../../core/state/netra_state.dart';
import '../widgets/glowing_orb.dart';

class FloatingCapsuleWindow extends ConsumerWidget {
  final VoidCallback onToggleListen;
  final VoidCallback onStop;

  const FloatingCapsuleWindow({
    super.key,
    required this.onToggleListen,
    required this.onStop,
  });

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final state = ref.watch(netraStateProvider);
    final amplitude = ref.watch(audioAmplitudeProvider);

    return Scaffold(
      backgroundColor: Colors.transparent,
      body: Center(
        child: Container(
          width: NetraConstants.capsuleWidth,
          height: NetraConstants.capsuleHeight,
          padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
          decoration: BoxDecoration(
            color: NetraConstants.backgroundObsidian.withValues(alpha: 0.92),
            borderRadius: BorderRadius.circular(32),
            border: Border.all(
              color: _getBorderColor(state.mode),
              width: 1.2,
            ),
            boxShadow: [
              BoxShadow(
                color: Colors.black.withValues(alpha: 0.55),
                blurRadius: 16,
                offset: const Offset(0, 6),
              ),
              BoxShadow(
                color: _getGlowColor(state.mode).withValues(alpha: 0.25),
                blurRadius: 20,
                spreadRadius: 2,
              ),
            ],
          ),
          child: Row(
            children: [
              // Mini Glowing Orb Indicator
              GlowingOrb(
                mode: state.mode,
                amplitude: amplitude,
                size: 34,
                onTap: onToggleListen,
              ),
              const SizedBox(width: 12),

              // Dynamic Status Label & Feedback
              Expanded(
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      'NETRA',
                      style: TextStyle(
                        fontSize: 10,
                        fontWeight: FontWeight.w700,
                        color: _getGlowColor(state.mode),
                        letterSpacing: 1.2,
                      ),
                    ),
                    const SizedBox(height: 2),
                    AnimatedSwitcher(
                      duration: const Duration(milliseconds: 250),
                      child: Text(
                        state.currentTranscript.isNotEmpty
                            ? state.currentTranscript
                            : state.mode.label,
                        key: ValueKey(state.currentTranscript.isNotEmpty
                            ? state.currentTranscript
                            : state.mode.label),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                          fontSize: 12,
                          fontWeight: FontWeight.w500,
                          color: Colors.white,
                        ),
                      ),
                    ),
                  ],
                ),
              ),

              // Action button (Stop / Cancel or Mic)
              if (state.mode == AssistantMode.speaking ||
                  state.mode == AssistantMode.thinking ||
                  state.mode == AssistantMode.listening)
                IconButton(
                  icon: const Icon(Icons.close_rounded, size: 18),
                  color: Colors.white70,
                  tooltip: 'Cancel',
                  onPressed: onStop,
                )
              else
                IconButton(
                  icon: const Icon(Icons.mic_none_rounded, size: 18),
                  color: NetraConstants.accentCyan,
                  tooltip: 'Activate NETRA',
                  onPressed: onToggleListen,
                ),
            ],
          ),
        ),
      ),
    );
  }

  Color _getBorderColor(AssistantMode mode) {
    switch (mode) {
      case AssistantMode.idle:
        return NetraConstants.surfaceCardBorder;
      case AssistantMode.listening:
        return NetraConstants.accentCyan.withValues(alpha: 0.8);
      case AssistantMode.thinking:
        return NetraConstants.accentAmber.withValues(alpha: 0.8);
      case AssistantMode.speaking:
        return NetraConstants.accentGreen.withValues(alpha: 0.8);
    }
  }

  Color _getGlowColor(AssistantMode mode) {
    switch (mode) {
      case AssistantMode.idle:
        return NetraConstants.accentIndigo;
      case AssistantMode.listening:
        return NetraConstants.accentCyan;
      case AssistantMode.thinking:
        return NetraConstants.accentAmber;
      case AssistantMode.speaking:
        return NetraConstants.accentGreen;
    }
  }
}

