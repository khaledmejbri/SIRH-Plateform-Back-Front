import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';

import '../../../core/theme/app_theme.dart';
import '../data/assistant_models.dart';
import '../providers/assistant_provider.dart';

/// Écran Chatbot RH guidé (M11).
class AssistantScreen extends ConsumerStatefulWidget {
  const AssistantScreen({super.key});

  @override
  ConsumerState<AssistantScreen> createState() => _AssistantScreenState();
}

class _AssistantScreenState extends ConsumerState<AssistantScreen> {
  final _inputController = TextEditingController();
  final _scrollController = ScrollController();

  @override
  void dispose() {
    _inputController.dispose();
    _scrollController.dispose();
    super.dispose();
  }

  void _envoyer([String? preset]) {
    final texte = (preset ?? _inputController.text).trim();
    if (texte.isEmpty) return;
    if (preset == null) {
      _inputController.clear();
    }
    ref.read(assistantProvider.notifier).envoyerMessage(texte);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (_scrollController.hasClients) {
        _scrollController.animateTo(
          _scrollController.position.maxScrollExtent + 120,
          duration: const Duration(milliseconds: 250),
          curve: Curves.easeOut,
        );
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(assistantProvider);

    return Scaffold(
      backgroundColor: AppTheme.background,
      appBar: AppBar(
        backgroundColor: AppTheme.surface,
        title: const Row(
          children: [
            CircleAvatar(
              radius: 15,
              backgroundColor: AppTheme.primarySurface,
              child: Icon(
                Icons.smart_toy_rounded,
                size: 18,
                color: AppTheme.primary,
              ),
            ),
            SizedBox(width: 10),
            Text('Assistant RH'),
          ],
        ),
        actions: [
          if (state.messages.isNotEmpty)
            IconButton(
              icon: const Icon(Icons.refresh_rounded),
              tooltip: 'Nouvelle conversation',
              onPressed: () =>
                  ref.read(assistantProvider.notifier).nouvelleConversation(),
            ),
        ],
      ),
      body: Column(
        children: [
          if (state.errorMessage != null)
            Container(
              width: double.infinity,
              color: AppTheme.errorSurface,
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
              child: Text(
                state.errorMessage!,
                style: const TextStyle(
                  color: AppTheme.errorDark,
                  fontSize: 12,
                  fontWeight: FontWeight.w500,
                ),
              ),
            ),

          Expanded(
            child: state.messages.isEmpty
                ? _AccueilAssistant(
                    suggestions: state.suggestions,
                    isLoading: state.isLoadingSuggestions,
                    onSelectSuggestion: (s) => _envoyer(s.question),
                  )
                : ListView.separated(
                    controller: _scrollController,
                    padding: const EdgeInsets.all(16),
                    itemCount: state.messages.length,
                    separatorBuilder: (_, __) => const SizedBox(height: 12),
                    itemBuilder: (_, i) {
                      final msg = state.messages[i];
                      return _MessageBulle(
                        message: msg,
                        onActionTap: (route) {
                          if (route.startsWith('/')) {
                            context.push(route);
                          }
                        },
                        onFeedback: (fb) => ref
                            .read(assistantProvider.notifier)
                            .donnerFeedback(msg.id, fb),
                      );
                    },
                  ),
          ),

          // Suggestions rapides horizontales pendant la conversation
          if (state.messages.isNotEmpty && state.suggestions.isNotEmpty)
            SizedBox(
              height: 44,
              child: ListView.separated(
                scrollDirection: Axis.horizontal,
                padding: const EdgeInsets.symmetric(horizontal: 16),
                itemCount: state.suggestions.length,
                separatorBuilder: (_, __) => const SizedBox(width: 8),
                itemBuilder: (_, i) {
                  final s = state.suggestions[i];
                  return ActionChip(
                    label: Text(
                      s.libelle,
                      style: const TextStyle(
                        fontSize: 12,
                        color: AppTheme.primaryDark,
                      ),
                    ),
                    backgroundColor: AppTheme.primarySurface,
                    side: BorderSide.none,
                    onPressed: state.isStreaming ? null : () => _envoyer(s.question),
                  );
                },
              ),
            ),

          // Barre de saisie
          Container(
            color: AppTheme.surface,
            padding: EdgeInsets.fromLTRB(
              12,
              8,
              12,
              8 + MediaQuery.of(context).padding.bottom,
            ),
            child: Row(
              children: [
                Expanded(
                  child: TextField(
                    controller: _inputController,
                    textInputAction: TextInputAction.send,
                    minLines: 1,
                    maxLines: 3,
                    onSubmitted: (_) => _envoyer(),
                    decoration: InputDecoration(
                      hintText: 'Posez votre question RH…',
                      filled: true,
                      fillColor: AppTheme.surfaceMuted,
                      contentPadding: const EdgeInsets.symmetric(
                        horizontal: 16,
                        vertical: 10,
                      ),
                      border: OutlineInputBorder(
                        borderRadius: BorderRadius.circular(24),
                        borderSide: BorderSide.none,
                      ),
                    ),
                  ),
                ),
                const SizedBox(width: 8),
                IconButton.filled(
                  onPressed: state.isStreaming ? null : () => _envoyer(),
                  icon: state.isStreaming
                      ? const SizedBox(
                          width: 18,
                          height: 18,
                          child: CircularProgressIndicator(
                            strokeWidth: 2,
                            color: Colors.white,
                          ),
                        )
                      : const Icon(Icons.send_rounded, size: 20),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _AccueilAssistant extends StatelessWidget {
  const _AccueilAssistant({
    required this.suggestions,
    required this.isLoading,
    required this.onSelectSuggestion,
  });

  final List<ChatbotSuggestion> suggestions;
  final bool isLoading;
  final ValueChanged<ChatbotSuggestion> onSelectSuggestion;

  @override
  Widget build(BuildContext context) {
    return SingleChildScrollView(
      padding: const EdgeInsets.all(20),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Container(
            padding: const EdgeInsets.all(18),
            decoration: BoxDecoration(
              color: AppTheme.surface,
              borderRadius: BorderRadius.circular(16),
              border: Border.all(color: AppTheme.border, width: 0.5),
            ),
            child: Row(
              children: [
                Container(
                  width: 48,
                  height: 48,
                  decoration: BoxDecoration(
                    color: AppTheme.primarySurface,
                    borderRadius: BorderRadius.circular(14),
                  ),
                  child: const Icon(
                    Icons.smart_toy_rounded,
                    color: AppTheme.primary,
                    size: 26,
                  ),
                ),
                const SizedBox(width: 14),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        'Bonjour !',
                        style: Theme.of(context).textTheme.titleMedium,
                      ),
                      const SizedBox(height: 2),
                      Text(
                        'Je vous aide à consulter vos soldes, déposer une demande ou naviguer dans RH Connect.',
                        style: Theme.of(context).textTheme.bodySmall,
                      ),
                    ],
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 20),
          Text(
            'Suggestions rapides',
            style: Theme.of(context).textTheme.titleSmall,
          ),
          const SizedBox(height: 10),
          if (isLoading)
            const Center(
              child: Padding(
                padding: EdgeInsets.all(16),
                child: CircularProgressIndicator(strokeWidth: 2),
              ),
            )
          else if (suggestions.isEmpty)
            Text(
              'Posez une question ci-dessous pour démarrer.',
              style: Theme.of(context).textTheme.bodyMedium,
            )
          else
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: suggestions
                  .map(
                    (s) => ActionChip(
                      avatar: const Icon(
                        Icons.auto_awesome_rounded,
                        size: 16,
                        color: AppTheme.primary,
                      ),
                      label: Text(s.libelle),
                      backgroundColor: AppTheme.surface,
                      side: const BorderSide(color: AppTheme.border),
                      onPressed: () => onSelectSuggestion(s),
                    ),
                  )
                  .toList(),
            ),
        ],
      ),
    );
  }
}

class _MessageBulle extends StatelessWidget {
  const _MessageBulle({
    required this.message,
    required this.onActionTap,
    required this.onFeedback,
  });

  final ChatbotMessage message;
  final ValueChanged<String> onActionTap;
  final ValueChanged<String> onFeedback;

  @override
  Widget build(BuildContext context) {
    final isUser = message.estUtilisateur;
    return Align(
      alignment: isUser ? Alignment.centerRight : Alignment.centerLeft,
      child: ConstrainedBox(
        constraints: BoxConstraints(
          maxWidth: MediaQuery.of(context).size.width * 0.82,
        ),
        child: Container(
          padding: const EdgeInsets.all(14),
          decoration: BoxDecoration(
            color: isUser ? AppTheme.primary : AppTheme.surface,
            borderRadius: BorderRadius.circular(16).copyWith(
              bottomRight: isUser ? const Radius.circular(4) : null,
              bottomLeft: !isUser ? const Radius.circular(4) : null,
            ),
            border: isUser
                ? null
                : Border.all(color: AppTheme.border, width: 0.5),
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (message.contenu.isEmpty && message.enStreaming)
                const SizedBox(
                  height: 18,
                  width: 18,
                  child: CircularProgressIndicator(strokeWidth: 2),
                )
              else
                Text(
                  message.contenu,
                  style: TextStyle(
                    fontSize: 14,
                    height: 1.45,
                    color: isUser ? Colors.white : AppTheme.textPrimary,
                  ),
                ),

              // Boutons d'action guidée
              if (!isUser && message.actions.isNotEmpty) ...[
                const SizedBox(height: 10),
                Wrap(
                  spacing: 8,
                  runSpacing: 6,
                  children: message.actions
                      .map(
                        (a) => OutlinedButton.icon(
                          onPressed: () => onActionTap(a.route),
                          icon: const Icon(Icons.arrow_forward_rounded, size: 16),
                          label: Text(a.libelle),
                          style: OutlinedButton.styleFrom(
                            foregroundColor: AppTheme.primaryDark,
                            backgroundColor: AppTheme.primarySurface,
                            side: const BorderSide(color: AppTheme.primaryLight),
                            padding: const EdgeInsets.symmetric(
                              horizontal: 12,
                              vertical: 8,
                            ),
                            minimumSize: Size.zero,
                            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                            textStyle: const TextStyle(
                              fontSize: 13,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ),
                      )
                      .toList(),
                ),
              ],

              // Feedback Utile / Inutile
              if (!isUser && !message.enStreaming && message.contenu.isNotEmpty)
                Padding(
                  padding: const EdgeInsets.only(top: 8),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      _FeedbackBtn(
                        icon: Icons.thumb_up_outlined,
                        activeIcon: Icons.thumb_up_rounded,
                        selected: message.feedback == 'UTILE',
                        tooltip: 'Utile',
                        activeColor: AppTheme.success,
                        onTap: () => onFeedback('UTILE'),
                      ),
                      const SizedBox(width: 6),
                      _FeedbackBtn(
                        icon: Icons.thumb_down_outlined,
                        activeIcon: Icons.thumb_down_rounded,
                        selected: message.feedback == 'INUTILE',
                        tooltip: 'Inutile',
                        activeColor: AppTheme.error,
                        onTap: () => onFeedback('INUTILE'),
                      ),
                    ],
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _FeedbackBtn extends StatelessWidget {
  const _FeedbackBtn({
    required this.icon,
    required this.activeIcon,
    required this.selected,
    required this.tooltip,
    required this.activeColor,
    required this.onTap,
  });

  final IconData icon;
  final IconData activeIcon;
  final bool selected;
  final String tooltip;
  final Color activeColor;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(8),
      child: Tooltip(
        message: tooltip,
        child: Padding(
          padding: const EdgeInsets.all(4),
          child: Icon(
            selected ? activeIcon : icon,
            size: 16,
            color: selected ? activeColor : AppTheme.textTertiary,
          ),
        ),
      ),
    );
  }
}
