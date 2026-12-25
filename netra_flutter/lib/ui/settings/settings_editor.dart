import 'package:material_ui/material_ui.dart';

import '../../core/constants.dart';
import '../../core/models/app_settings.dart';
import '../../services/api_service.dart';
import '../../services/gemini_service.dart';

/// Reusable settings form used on first-run onboarding and in the in-app
/// settings sheet.
class SettingsEditor extends StatefulWidget {
  final AppSettings initialSettings;
  final Future<void> Function(AppSettings settings) onSave;
  final String submitLabel;
  final bool showCancel;
  final VoidCallback? onCancel;
  final bool showHeaderNote;

  const SettingsEditor({
    super.key,
    required this.initialSettings,
    required this.onSave,
    this.submitLabel = 'Save settings',
    this.showCancel = false,
    this.onCancel,
    this.showHeaderNote = false,
  });

  @override
  State<SettingsEditor> createState() => _SettingsEditorState();
}

class _SettingsEditorState extends State<SettingsEditor> {
  late AssistantBackendMode _mode;
  late final TextEditingController _backendUrlController;
  late final TextEditingController _geminiKeyController;
  late final TextEditingController _geminiModelController;
  late final TextEditingController _groqKeyController;

  String? _error;
  String? _testMessage;
  bool _testPassed = false;
  bool _testing = false;
  bool _saving = false;

  @override
  void initState() {
    super.initState();
    final s = widget.initialSettings;
    _mode = s.mode;
    _backendUrlController = TextEditingController(text: s.backendUrl);
    _geminiKeyController = TextEditingController(text: s.geminiApiKey);
    _geminiModelController = TextEditingController(
      text: s.geminiModel.isEmpty
          ? NetraConstants.defaultGeminiModel
          : s.geminiModel,
    );
    _groqKeyController = TextEditingController(text: s.groqApiKey);
  }

  @override
  void dispose() {
    _backendUrlController.dispose();
    _geminiKeyController.dispose();
    _geminiModelController.dispose();
    _groqKeyController.dispose();
    super.dispose();
  }

  AppSettings _buildSettings() {
    return widget.initialSettings.copyWith(
      mode: _mode,
      backendUrl: _backendUrlController.text.trim(),
      geminiApiKey: _geminiKeyController.text.trim(),
      geminiModel: _geminiModelController.text.trim().isEmpty
          ? NetraConstants.defaultGeminiModel
          : _geminiModelController.text.trim(),
      groqApiKey: _groqKeyController.text.trim(),
      onboarded: true,
    );
  }

  String? _validate(AppSettings settings) {
    if (settings.mode == AssistantBackendMode.direct) {
      if (!settings.hasGeminiKey) {
        return 'Enter your Gemini API key to use NETRA Cloud mode.';
      }
      if (settings.hasBackendUrl && !_isValidUrl(settings.backendUrl)) {
        return 'The daemon URL looks invalid. Use a full http:// or https:// address.';
      }
    } else {
      if (!settings.hasBackendUrl) {
        return 'Enter the URL of your NETRA daemon (for example http://192.168.1.15:8080).';
      }
      if (!_isValidUrl(settings.backendUrl)) {
        return 'Enter a valid URL including http:// or https:// and a host.';
      }
    }
    return null;
  }

  bool _isValidUrl(String value) {
    final uri = Uri.tryParse(value);
    return uri != null &&
        (uri.scheme == 'http' || uri.scheme == 'https') &&
        uri.host.isNotEmpty;
  }

  Future<void> _handleSave() async {
    if (_saving || _testing) return;
    final settings = _buildSettings();
    final validationError = _validate(settings);
    if (validationError != null) {
      setState(() {
        _error = validationError;
        _testMessage = null;
      });
      return;
    }
    setState(() {
      _error = null;
      _saving = true;
    });
    try {
      await widget.onSave(settings);
    } catch (e) {
      if (mounted) {
        setState(() {
          _error = 'Could not save settings: $e';
        });
      }
    } finally {
      if (mounted) {
        setState(() => _saving = false);
      }
    }
  }

  Future<void> _handleTest() async {
    if (_testing || _saving) return;
    final settings = _buildSettings();
    if (_mode == AssistantBackendMode.daemon &&
        !_isValidUrl(settings.backendUrl)) {
      setState(() {
        _error = 'Enter a valid daemon URL first.';
        _testMessage = null;
      });
      return;
    }
    if (_mode == AssistantBackendMode.direct && !settings.hasGeminiKey) {
      setState(() {
        _error = 'Enter your Gemini API key first.';
        _testMessage = null;
      });
      return;
    }

    setState(() {
      _testing = true;
      _error = null;
      _testMessage = 'Testing connection...';
      _testPassed = false;
    });

    try {
      if (_mode == AssistantBackendMode.direct) {
        final gemini = GeminiService();
        try {
          await gemini.validateApiKey(settings.geminiApiKey);
        } finally {
          gemini.dispose();
        }
        if (!mounted) return;
        setState(() {
          _testPassed = true;
          _testMessage = 'Gemini API key verified â€” cloud mode is ready.';
        });
      } else {
        final api = ApiService(baseUrl: settings.backendUrl);
        try {
          final online = await api.checkHealth();
          if (!mounted) return;
          setState(() {
            _testPassed = online;
            _testMessage = online
                ? 'Connected to NETRA daemon successfully.'
                : 'Could not reach the daemon. Check that it is running and the URL is reachable from this device.';
          });
        } finally {
          api.dispose();
        }
      }
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _testPassed = false;
        _testMessage = e.toString();
      });
    } finally {
      if (mounted) {
        setState(() => _testing = false);
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final isDirect = _mode == AssistantBackendMode.direct;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (widget.showHeaderNote) ...[
          Text(
            'Choose how NETRA connects',
            style: TextStyle(
              fontSize: 13,
              fontWeight: FontWeight.w600,
              color: Colors.white.withValues(alpha: 0.75),
            ),
          ),
          const SizedBox(height: 10),
        ],
        Row(
          children: [
            Expanded(
              child: _ModeCard(
                selected: isDirect,
                icon: Icons.cloud_queue_rounded,
                title: 'NETRA Cloud',
                subtitle: 'Works anywhere.\nUses Gemini directly.',
                onTap: () {
                  setState(() {
                    _mode = AssistantBackendMode.direct;
                    _error = null;
                    _testMessage = null;
                  });
                },
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              child: _ModeCard(
                selected: !isDirect,
                icon: Icons.computer_rounded,
                title: 'PC Daemon',
                subtitle: 'Connect to NETRA\non your PC or server.',
                onTap: () {
                  setState(() {
                    _mode = AssistantBackendMode.daemon;
                    _error = null;
                    _testMessage = null;
                  });
                },
              ),
            ),
          ],
        ),
        const SizedBox(height: 18),
        if (isDirect) ...[
          _SecretField(
            label: 'Gemini API key',
            hint: 'AIza...',
            controller: _geminiKeyController,
            helper: 'Required. Free key at aistudio.google.com/app/apikey',
          ),
          const SizedBox(height: 14),
          _PlainField(
            label: 'Gemini model',
            hint: NetraConstants.defaultGeminiModel,
            controller: _geminiModelController,
            helper: 'Default: ${NetraConstants.defaultGeminiModel}',
          ),
          const SizedBox(height: 14),
          _SecretField(
            label: 'Groq API key (for voice)',
            hint: 'gsk_...',
            controller: _groqKeyController,
            helper:
                'Optional for typing. Required to talk to NETRA with the microphone.\nFree key at console.groq.com/keys',
          ),
        ] else ...[
          _PlainField(
            label: 'NETRA daemon URL',
            hint: 'http://192.168.1.15:8080',
            controller: _backendUrlController,
            helper:
                'Start NETRA on your PC, then enter its Wi-Fi IP or hosted URL.\nEmulator default: http://10.0.2.2:8080',
            keyboardType: TextInputType.url,
          ),
          const SizedBox(height: 14),
          _SecretField(
            label: 'Groq API key (optional fallback)',
            hint: 'gsk_...',
            controller: _groqKeyController,
            helper:
                'Usually not needed â€” the daemon transcribes audio with its own GROQ_API_KEY.\nAdd one only if your daemon has no Groq key configured.',
          ),
        ],
        if (_testMessage != null) ...[
          const SizedBox(height: 14),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Icon(
                _testPassed
                    ? Icons.check_circle_rounded
                    : (_testing
                        ? Icons.sync_rounded
                        : Icons.error_outline_rounded),
                size: 16,
                color: _testPassed
                    ? NetraConstants.accentGreen
                    : (_testing ? Colors.white54 : NetraConstants.accentAmber),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  _testMessage!,
                  style: TextStyle(
                    fontSize: 12,
                    height: 1.35,
                    color: _testPassed
                        ? NetraConstants.accentGreen
                        : Colors.white70,
                  ),
                ),
              ),
            ],
          ),
        ],
        if (_error != null) ...[
          const SizedBox(height: 12),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              const Icon(Icons.error_outline_rounded,
                  size: 16, color: NetraConstants.accentRed),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  _error!,
                  style: const TextStyle(
                    fontSize: 12,
                    height: 1.35,
                    color: NetraConstants.accentRed,
                  ),
                ),
              ),
            ],
          ),
        ],
        const SizedBox(height: 20),
        Row(
          children: [
            if (widget.showCancel) ...[
              TextButton(
                onPressed: _saving ? null : widget.onCancel,
                child: const Text('Cancel',
                    style: TextStyle(color: Colors.white60)),
              ),
              const SizedBox(width: 4),
            ],
            Expanded(
              child: OutlinedButton.icon(
                onPressed: _testing || _saving ? null : _handleTest,
                icon: _testing
                    ? const SizedBox(
                        width: 14,
                        height: 14,
                        child: CircularProgressIndicator(strokeWidth: 2),
                      )
                    : const Icon(Icons.wifi_tethering_rounded, size: 16),
                label: Text(_testing ? 'Testing...' : 'Test'),
                style: OutlinedButton.styleFrom(
                  foregroundColor: NetraConstants.accentCyan,
                  side: const BorderSide(color: NetraConstants.surfaceCardBorder),
                  padding: const EdgeInsets.symmetric(vertical: 12),
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(12),
                  ),
                ),
              ),
            ),
            const SizedBox(width: 10),
            Expanded(
              flex: 2,
              child: ElevatedButton(
                onPressed: _saving || _testing ? null : _handleSave,
                style: ElevatedButton.styleFrom(
                  backgroundColor: NetraConstants.accentCyan,
                  foregroundColor: Colors.black,
                  padding: const EdgeInsets.symmetric(vertical: 12),
                  shape: RoundedRectangleBorder(
                    borderRadius: BorderRadius.circular(12),
                  ),
                ),
                child: _saving
                    ? const SizedBox(
                        width: 16,
                        height: 16,
                        child: CircularProgressIndicator(
                          strokeWidth: 2,
                          color: Colors.black,
                        ),
                      )
                    : Text(
                        widget.submitLabel,
                        style: const TextStyle(fontWeight: FontWeight.w700),
                      ),
              ),
            ),
          ],
        ),
      ],
    );
  }
}

class _ModeCard extends StatelessWidget {
  final bool selected;
  final IconData icon;
  final String title;
  final String subtitle;
  final VoidCallback onTap;

  const _ModeCard({
    required this.selected,
    required this.icon,
    required this.title,
    required this.subtitle,
    required this.onTap,
  });

  @override
  Widget build(BuildContext context) {
    return Material(
      color: Colors.transparent,
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(14),
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 180),
          padding: const EdgeInsets.all(12),
          decoration: BoxDecoration(
            color: selected
                ? NetraConstants.accentCyan.withValues(alpha: 0.1)
                : NetraConstants.backgroundObsidian,
            borderRadius: BorderRadius.circular(14),
            border: Border.all(
              color: selected
                  ? NetraConstants.accentCyan
                  : NetraConstants.surfaceCardBorder,
              width: selected ? 1.4 : 1,
            ),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  Icon(
                    icon,
                    size: 20,
                    color: selected
                        ? NetraConstants.accentCyan
                        : Colors.white60,
                  ),
                  const Spacer(),
                  if (selected)
                    const Icon(
                      Icons.check_circle_rounded,
                      size: 16,
                      color: NetraConstants.accentCyan,
                    ),
                ],
              ),
              const SizedBox(height: 8),
              Text(
                title,
                style: TextStyle(
                  fontSize: 13,
                  fontWeight: FontWeight.w700,
                  color: selected ? Colors.white : Colors.white70,
                ),
              ),
              const SizedBox(height: 3),
              Text(
                subtitle,
                style: TextStyle(
                  fontSize: 11,
                  height: 1.3,
                  color: Colors.white.withValues(alpha: 0.45),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _PlainField extends StatelessWidget {
  final String label;
  final String hint;
  final String helper;
  final TextEditingController controller;
  final TextInputType? keyboardType;

  const _PlainField({
    required this.label,
    required this.hint,
    required this.helper,
    required this.controller,
    this.keyboardType,
  });

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          style: const TextStyle(
            fontSize: 12,
            fontWeight: FontWeight.w600,
            color: Colors.white70,
          ),
        ),
        const SizedBox(height: 6),
        TextField(
          controller: controller,
          keyboardType: keyboardType,
          autocorrect: false,
          enableSuggestions: false,
          style: const TextStyle(color: Colors.white, fontSize: 14),
          decoration: InputDecoration(
            filled: true,
            fillColor: NetraConstants.backgroundObsidian,
            hintText: hint,
            hintStyle: TextStyle(color: Colors.white.withValues(alpha: 0.3)),
            isDense: true,
            contentPadding:
                const EdgeInsets.symmetric(horizontal: 14, vertical: 13),
            border: OutlineInputBorder(
              borderRadius: BorderRadius.circular(10),
              borderSide:
                  const BorderSide(color: NetraConstants.surfaceCardBorder),
            ),
            enabledBorder: OutlineInputBorder(
              borderRadius: BorderRadius.circular(10),
              borderSide:
                  const BorderSide(color: NetraConstants.surfaceCardBorder),
            ),
            focusedBorder: OutlineInputBorder(
              borderRadius: BorderRadius.circular(10),
              borderSide: const BorderSide(color: NetraConstants.accentCyan),
            ),
          ),
        ),
        const SizedBox(height: 5),
        Text(
          helper,
          style: TextStyle(
            fontSize: 11,
            height: 1.35,
            color: Colors.white.withValues(alpha: 0.38),
          ),
        ),
      ],
    );
  }
}

class _SecretField extends StatefulWidget {
  final String label;
  final String hint;
  final String helper;
  final TextEditingController controller;

  const _SecretField({
    required this.label,
    required this.hint,
    required this.helper,
    required this.controller,
  });

  @override
  State<_SecretField> createState() => _SecretFieldState();
}

class _SecretFieldState extends State<_SecretField> {
  bool _obscure = true;

  @override
  Widget build(BuildContext context) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          widget.label,
          style: const TextStyle(
            fontSize: 12,
            fontWeight: FontWeight.w600,
            color: Colors.white70,
          ),
        ),
        const SizedBox(height: 6),
        TextField(
          controller: widget.controller,
          obscureText: _obscure,
          autocorrect: false,
          enableSuggestions: false,
          style: const TextStyle(color: Colors.white, fontSize: 14),
          decoration: InputDecoration(
            filled: true,
            fillColor: NetraConstants.backgroundObsidian,
            hintText: widget.hint,
            hintStyle: TextStyle(color: Colors.white.withValues(alpha: 0.3)),
            isDense: true,
            contentPadding:
                const EdgeInsets.symmetric(horizontal: 14, vertical: 13),
            suffixIcon: IconButton(
              tooltip: _obscure ? 'Show key' : 'Hide key',
              icon: Icon(
                _obscure
                    ? Icons.visibility_off_outlined
                    : Icons.visibility_outlined,
                size: 18,
                color: Colors.white54,
              ),
              onPressed: () => setState(() => _obscure = !_obscure),
            ),
            border: OutlineInputBorder(
              borderRadius: BorderRadius.circular(10),
              borderSide:
                  const BorderSide(color: NetraConstants.surfaceCardBorder),
            ),
            enabledBorder: OutlineInputBorder(
              borderRadius: BorderRadius.circular(10),
              borderSide:
                  const BorderSide(color: NetraConstants.surfaceCardBorder),
            ),
            focusedBorder: OutlineInputBorder(
              borderRadius: BorderRadius.circular(10),
              borderSide: const BorderSide(color: NetraConstants.accentCyan),
            ),
          ),
        ),
        const SizedBox(height: 5),
        Text(
          widget.helper,
          style: TextStyle(
            fontSize: 11,
            height: 1.35,
            color: Colors.white.withValues(alpha: 0.38),
          ),
        ),
      ],
    );
  }
}

