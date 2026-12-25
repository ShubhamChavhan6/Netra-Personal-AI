import 'package:material_ui/material_ui.dart';

import '../../core/constants.dart';
import '../../core/state/netra_state.dart';

class ChatBubblesView extends StatelessWidget {
  final List<ChatMessage> messages;
  final ScrollController scrollController;
  final String emptyHint;

  const ChatBubblesView({
    super.key,
    required this.messages,
    required this.scrollController,
    this.emptyHint = 'Tap the orb or type a message to begin',
  });

  @override
  Widget build(BuildContext context) {
    if (messages.isEmpty) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 32),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(
                Icons.fingerprint_rounded,
                size: 48,
                color: Colors.white.withValues(alpha: 0.2),
              ),
              const SizedBox(height: 12),
              Text(
                'NETRA Assistant Ready',
                style: TextStyle(
                  fontSize: 16,
                  fontWeight: FontWeight.w500,
                  color: Colors.white.withValues(alpha: 0.55),
                ),
              ),
              const SizedBox(height: 6),
              Text(
                emptyHint,
                textAlign: TextAlign.center,
                style: TextStyle(
                  fontSize: 13,
                  color: Colors.white.withValues(alpha: 0.34),
                ),
              ),
            ],
          ),
        ),
      );
    }

    final maxWidth = MediaQuery.of(context).size.width * 0.78;

    return ListView.builder(
      controller: scrollController,
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
      itemCount: messages.length,
      itemBuilder: (context, index) {
        final msg = messages[index];
        return Align(
          alignment: msg.isUser ? Alignment.centerRight : Alignment.centerLeft,
          child: Container(
            margin: const EdgeInsets.symmetric(vertical: 6),
            constraints: BoxConstraints(maxWidth: maxWidth),
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
            decoration: BoxDecoration(
              color: msg.isUser
                  ? NetraConstants.accentIndigo.withValues(alpha: 0.85)
                  : NetraConstants.surfaceCard,
              borderRadius: BorderRadius.only(
                topLeft: const Radius.circular(16),
                topRight: const Radius.circular(16),
                bottomLeft: Radius.circular(msg.isUser ? 16 : 4),
                bottomRight: Radius.circular(msg.isUser ? 4 : 16),
              ),
              border: Border.all(
                color: msg.isUser
                    ? NetraConstants.accentIndigo
                    : NetraConstants.surfaceCardBorder,
                width: 1,
              ),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Icon(
                      msg.isUser
                          ? Icons.person_outline_rounded
                          : Icons.auto_awesome_rounded,
                      size: 14,
                      color: msg.isUser
                          ? Colors.white.withValues(alpha: 0.8)
                          : NetraConstants.accentCyan,
                    ),
                    const SizedBox(width: 6),
                    Text(
                      msg.isUser ? 'You' : 'NETRA',
                      style: TextStyle(
                        fontSize: 11,
                        fontWeight: FontWeight.w600,
                        color: msg.isUser
                            ? Colors.white.withValues(alpha: 0.8)
                            : NetraConstants.accentCyan,
                        letterSpacing: 0.5,
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 6),
                SelectableText(
                  msg.text,
                  style: const TextStyle(
                    fontSize: 14,
                    height: 1.4,
                    color: Colors.white,
                  ),
                ),
              ],
            ),
          ),
        );
      },
    );
  }
}

