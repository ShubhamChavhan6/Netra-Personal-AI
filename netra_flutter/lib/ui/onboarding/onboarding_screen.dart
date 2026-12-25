import 'package:material_ui/material_ui.dart';

import '../../core/constants.dart';
import '../../core/models/app_settings.dart';
import '../settings/settings_editor.dart';

class OnboardingScreen extends StatelessWidget {
  final AppSettings initialSettings;
  final Future<void> Function(AppSettings settings) onSave;

  const OnboardingScreen({
    super.key,
    required this.initialSettings,
    required this.onSave,
  });

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: NetraConstants.backgroundObsidian,
      body: SafeArea(
        child: SingleChildScrollView(
          padding: const EdgeInsets.fromLTRB(20, 28, 20, 28),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Center(
                child: Container(
                  width: 76,
                  height: 76,
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    gradient: const RadialGradient(
                      colors: [
                        NetraConstants.accentCyan,
                        NetraConstants.accentIndigo,
                        Color(0xFF1A237E),
                      ],
                      stops: [0.0, 0.55, 1.0],
                    ),
                    boxShadow: [
                      BoxShadow(
                        color: NetraConstants.accentCyan
                            .withValues(alpha: 0.28),
                        blurRadius: 28,
                        spreadRadius: 2,
                      ),
                    ],
                  ),
                  child: const Icon(
                    Icons.remove_red_eye_rounded,
                    color: Colors.white,
                    size: 34,
                  ),
                ),
              ),
              const SizedBox(height: 16),
              const Text(
                'NETRA',
                textAlign: TextAlign.center,
                style: TextStyle(
                  fontSize: 28,
                  fontWeight: FontWeight.w800,
                  color: Colors.white,
                  letterSpacing: 4,
                ),
              ),
              const SizedBox(height: 6),
              Text(
                'Your personal AI assistant â€” chat, talk, and control your PC.',
                textAlign: TextAlign.center,
                style: TextStyle(
                  fontSize: 13,
                  height: 1.4,
                  color: Colors.white.withValues(alpha: 0.55),
                ),
              ),
              const SizedBox(height: 18),
              Wrap(
                alignment: WrapAlignment.center,
                spacing: 8,
                runSpacing: 8,
                children: const [
                  _FeaturePill(icon: Icons.chat_bubble_outline_rounded, label: 'Chat'),
                  _FeaturePill(icon: Icons.mic_none_rounded, label: 'Voice'),
                  _FeaturePill(icon: Icons.computer_rounded, label: 'PC control'),
                ],
              ),
              const SizedBox(height: 24),
              Container(
                padding: const EdgeInsets.all(18),
                decoration: BoxDecoration(
                  color: NetraConstants.surfaceCard,
                  borderRadius: BorderRadius.circular(20),
                  border: Border.all(color: NetraConstants.surfaceCardBorder),
                ),
                child: SettingsEditor(
                  initialSettings: initialSettings,
                  onSave: onSave,
                  submitLabel: 'Start using NETRA',
                  showHeaderNote: true,
                ),
              ),
              const SizedBox(height: 12),
              TextButton(
                onPressed: () => onSave(initialSettings.copyWith(onboarded: true)),
                child: const Text(
                  'Continue without setup',
                  style: TextStyle(color: Colors.white60, fontSize: 13),
                ),
              ),
              const SizedBox(height: 8),
              Text(
                'Your API keys are stored securely on this device only.',
                textAlign: TextAlign.center,
                style: TextStyle(
                  fontSize: 11,
                  color: Colors.white.withValues(alpha: 0.32),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _FeaturePill extends StatelessWidget {
  final IconData icon;
  final String label;

  const _FeaturePill({required this.icon, required this.label});

  @override
  Widget build(BuildContext context) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 7),
      decoration: BoxDecoration(
        color: NetraConstants.surfaceCard,
        borderRadius: BorderRadius.circular(20),
        border: Border.all(color: NetraConstants.surfaceCardBorder),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(icon, size: 15, color: NetraConstants.accentCyan),
          const SizedBox(width: 6),
          Text(
            label,
            style: const TextStyle(fontSize: 12, color: Colors.white70),
          ),
        ],
      ),
    );
  }
}

