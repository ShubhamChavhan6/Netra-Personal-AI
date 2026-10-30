import 'dart:math' as math;
import 'package:flutter/material.dart';
import '../../core/constants.dart';
import '../../core/state/netra_state.dart';

class GlowingOrb extends StatefulWidget {
  final AssistantMode mode;
  final double amplitude;
  final double size;
  final VoidCallback? onTap;

  const GlowingOrb({
    super.key,
    required this.mode,
    this.amplitude = 0.0,
    this.size = 180.0,
    this.onTap,
  });

  @override
  State<GlowingOrb> createState() => _GlowingOrbState();
}

class _GlowingOrbState extends State<GlowingOrb>
    with SingleTickerProviderStateMixin {
  late AnimationController _animController;

  @override
  void initState() {
    super.initState();
    _animController = AnimationController(
      vsync: this,
      duration: const Duration(seconds: 4),
    )..repeat();
  }

  @override
  void dispose() {
    _animController.dispose();
    super.dispose();
  }

  List<Color> _getModeColors() {
    switch (widget.mode) {
      case AssistantMode.idle:
        return [
          const Color(0xFF4A148C),
          const Color(0xFF1A237E),
          const Color(0xFF0D1B2A),
        ];
      case AssistantMode.listening:
        return [
          NetraConstants.accentCyan,
          const Color(0xFF00B0FF),
          const Color(0xFF004D40),
        ];
      case AssistantMode.thinking:
        return [
          NetraConstants.accentAmber,
          const Color(0xFFFF6D00),
          const Color(0xFF3E2723),
        ];
      case AssistantMode.speaking:
        return [
          NetraConstants.accentGreen,
          const Color(0xFF00E676),
          const Color(0xFF004D40),
        ];
    }
  }

  Color _getPrimaryAccent() {
    switch (widget.mode) {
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

  @override
  Widget build(BuildContext context) {
    final colors = _getModeColors();
    final accent = _getPrimaryAccent();

    return GestureDetector(
      onTap: widget.onTap,
      child: AnimatedBuilder(
        animation: _animController,
        builder: (context, child) {
          final time = _animController.value * 2 * math.pi;
          // Pulse scale based on audio amplitude or idle breathing
          final breathing = math.sin(time) * 0.06;
          final audioBump = widget.amplitude * 0.25;
          final scale = 1.0 + breathing + audioBump;

          return SizedBox(
            width: widget.size * 1.5,
            height: widget.size * 1.5,
            child: Stack(
              alignment: Alignment.center,
              children: [
                // Outer Diffuse Glow Ring
                Transform.scale(
                  scale: scale * 1.25,
                  child: Container(
                    width: widget.size,
                    height: widget.size,
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      boxShadow: [
                        BoxShadow(
                          color: accent.withOpacity(
                            widget.mode == AssistantMode.listening ? 0.6 : 0.35,
                          ),
                          blurRadius: widget.size * 0.6,
                          spreadRadius: widget.size * 0.15,
                        ),
                      ],
                    ),
                  ),
                ),

                // Rotating Ambient Wave Rings
                Transform.rotate(
                  angle: time * 0.5,
                  child: Container(
                    width: widget.size * scale * 1.12,
                    height: widget.size * scale * 1.12,
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      border: Border.all(
                        color: accent.withOpacity(0.3),
                        width: 1.5,
                      ),
                    ),
                  ),
                ),

                // Inner Core Orb with Mesh Gradient
                Transform.scale(
                  scale: scale,
                  child: Container(
                    width: widget.size,
                    height: widget.size,
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      gradient: RadialGradient(
                        center: Alignment(-0.25 * math.cos(time), -0.25 * math.sin(time)),
                        radius: 0.85,
                        colors: colors,
                        stops: const [0.0, 0.6, 1.0],
                      ),
                      boxShadow: [
                        BoxShadow(
                          color: accent.withOpacity(0.5),
                          blurRadius: 28,
                          offset: const Offset(0, 4),
                        ),
                      ],
                      border: Border.all(
                        color: Colors.white.withOpacity(0.2),
                        width: 1.5,
                      ),
                    ),
                    child: Center(
                      child: Icon(
                        _getIconForMode(),
                        size: widget.size * 0.28,
                        color: Colors.white.withOpacity(0.9),
                      ),
                    ),
                  ),
                ),
              ],
            ),
          );
        },
      ),
    );
  }

  IconData _getIconForMode() {
    switch (widget.mode) {
      case AssistantMode.idle:
        return Icons.mic_none_rounded;
      case AssistantMode.listening:
        return Icons.mic_rounded;
      case AssistantMode.thinking:
        return Icons.auto_awesome_rounded;
      case AssistantMode.speaking:
        return Icons.volume_up_rounded;
    }
  }
}
