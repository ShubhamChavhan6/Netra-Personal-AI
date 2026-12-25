import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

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
    this.size = 160.0,
    this.onTap,
  });

  @override
  State<GlowingOrb> createState() => _GlowingOrbState();
}

class _GlowingOrbState extends State<GlowingOrb>
    with SingleTickerProviderStateMixin {
  late final AnimationController _animController;

  @override
  void initState() {
    super.initState();
    _animController = AnimationController(
      vsync: this,
      duration: const Duration(seconds: 6),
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
        return const [
          Color(0xFF4A148C),
          Color(0xFF1A237E),
          Color(0xFF0D1B2A),
        ];
      case AssistantMode.listening:
        return const [
          NetraConstants.accentCyan,
          Color(0xFF00B0FF),
          Color(0xFF004D40),
        ];
      case AssistantMode.thinking:
        return const [
          NetraConstants.accentAmber,
          Color(0xFFFF6D00),
          Color(0xFF3E2723),
        ];
      case AssistantMode.speaking:
        return const [
          NetraConstants.accentGreen,
          Color(0xFF00E676),
          Color(0xFF004D40),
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

  @override
  Widget build(BuildContext context) {
    final colors = _getModeColors();
    final accent = _getPrimaryAccent();
    final canvasSize = widget.size * 1.5;
    final amplitude = widget.amplitude.clamp(0.0, 1.0).toDouble();

    return Semantics(
      button: true,
      label: 'NETRA voice assistant, ${widget.mode.label}',
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: widget.onTap,
        child: SizedBox(
          width: canvasSize,
          height: canvasSize,
          child: RepaintBoundary(
            child: Stack(
              alignment: Alignment.center,
              children: [
                AnimatedBuilder(
                  animation: _animController,
                  builder: (context, _) {
                    final time = _animController.value * 2 * math.pi;
                    return CustomPaint(
                      size: Size.square(canvasSize),
                      painter: _OrbPainter(
                        time: time,
                        mode: widget.mode,
                        amplitude: amplitude,
                        size: widget.size,
                        colors: colors,
                        accent: accent,
                      ),
                    );
                  },
                ),
                IgnorePointer(
                  child: Icon(
                    _getIconForMode(),
                    size: widget.size * 0.28,
                    color: Colors.white.withValues(alpha: 0.92),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// Lightweight gradient-based painter â€” avoids expensive per-frame BoxShadow
/// blurs while keeping the same neon glowing look at a smooth 60fps.
class _OrbPainter extends CustomPainter {
  final double time;
  final AssistantMode mode;
  final double amplitude;
  final double size;
  final List<Color> colors;
  final Color accent;

  const _OrbPainter({
    required this.time,
    required this.mode,
    required this.amplitude,
    required this.size,
    required this.colors,
    required this.accent,
  });

  @override
  void paint(Canvas canvas, Size canvasSize) {
    final center = Offset(canvasSize.width / 2, canvasSize.height / 2);

    final breathing = math.sin(time) * 0.04;
    final energy = mode == AssistantMode.listening
        ? amplitude * 0.22
        : mode == AssistantMode.speaking
            ? 0.04 + amplitude * 0.05
            : 0.0;
    final scale = 1.0 + breathing + energy;
    final orbRadius = (size / 2) * scale;

    // Outer diffuse glow using a radial gradient (cheap on GPU).
    final glowRadius = orbRadius * 1.5;
    final glowPaint = Paint()
      ..shader = RadialGradient(
        colors: [
          accent.withValues(alpha: mode == AssistantMode.listening ? 0.4 : 0.24),
          accent.withValues(alpha: 0.0),
        ],
        stops: const [0.0, 1.0],
      ).createShader(Rect.fromCircle(center: center, radius: glowRadius));
    canvas.drawCircle(center, glowRadius, glowPaint);

    // Ambient rotating ring arcs.
    final ringRadius = orbRadius * 1.16;
    final ringPaint = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.5
      ..strokeCap = StrokeCap.round
      ..color = accent.withValues(alpha: 0.3);
    canvas.save();
    canvas.translate(center.dx, center.dy);
    canvas.rotate(time * 0.25);
    canvas.drawArc(
      Rect.fromCircle(center: Offset.zero, radius: ringRadius),
      0.2,
      math.pi * 1.1,
      false,
      ringPaint,
    );
    canvas.rotate(-time * 0.55);
    ringPaint.color = accent.withValues(alpha: 0.14);
    canvas.drawArc(
      Rect.fromCircle(center: Offset.zero, radius: ringRadius * 1.1),
      math.pi,
      math.pi * 0.7,
      false,
      ringPaint,
    );
    canvas.restore();

    // Core orb gradient with slowly moving highlight.
    final orbRect = Rect.fromCircle(center: center, radius: orbRadius);
    final highlight = Alignment(
      0.25 * math.cos(time),
      0.25 * math.sin(time),
    );
    final orbPaint = Paint()
      ..shader = RadialGradient(
        center: highlight,
        radius: 1.0,
        colors: colors,
        stops: const [0.0, 0.6, 1.0],
      ).createShader(orbRect);
    canvas.drawCircle(center, orbRadius, orbPaint);

    // Subtle inner rim.
    canvas.drawCircle(
      center,
      orbRadius,
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1.5
        ..color = Colors.white.withValues(alpha: 0.18),
    );

    // Specular highlight.
    final highlightRect = Rect.fromCenter(
      center: center + Offset(-orbRadius * 0.32, -orbRadius * 0.4),
      width: orbRadius * 0.55,
      height: orbRadius * 0.26,
    );
    canvas.drawOval(
      highlightRect,
      Paint()..color = Colors.white.withValues(alpha: 0.14),
    );
  }

  @override
  bool shouldRepaint(covariant _OrbPainter oldDelegate) {
    return oldDelegate.time != time ||
        oldDelegate.mode != mode ||
        oldDelegate.amplitude != amplitude ||
        oldDelegate.size != size ||
        oldDelegate.accent != accent;
  }
}

