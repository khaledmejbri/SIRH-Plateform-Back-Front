import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/theme/app_theme.dart';
import '../../../core/widgets/rh_ui.dart';
import '../../auth/providers/collaborateur_notifier.dart';
import '../data/note_models.dart';
import '../providers/feed_provider.dart';

/// Feuille modale des commentaires collaborateurs sur une note de service.
class CommentairesSheet extends ConsumerStatefulWidget {
  const CommentairesSheet({super.key, required this.note});

  final NoteService note;

  @override
  ConsumerState<CommentairesSheet> createState() => _CommentairesSheetState();
}

class _CommentairesSheetState extends ConsumerState<CommentairesSheet> {
  final _controller = TextEditingController();

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  Future<void> _envoyer() async {
    final texte = _controller.text.trim();
    if (texte.isEmpty) return;
    final ok = await ref
        .read(commentairesProvider(widget.note.id).notifier)
        .ajouter(texte);
    if (ok && mounted) {
      _controller.clear();
    }
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(commentairesProvider(widget.note.id));
    final user = ref.watch(collaborateurNotifierProvider).valueOrNull;
    final currentCompteId = ref.watch(currentCompteIdProvider).valueOrNull;
    final estModerateur = user != null && (user.isRh || user.isAdmin);
    final bottomInset = MediaQuery.of(context).viewInsets.bottom;

    return SafeArea(
      child: Padding(
        padding: EdgeInsets.only(bottom: bottomInset),
        child: SizedBox(
          height: MediaQuery.of(context).size.height * 0.72,
          child: Column(
            children: [
              // Poignée + en-tête
              const SizedBox(height: 10),
              Container(
                width: 36,
                height: 4,
                decoration: BoxDecoration(
                  color: AppTheme.border,
                  borderRadius: BorderRadius.circular(2),
                ),
              ),
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 12, 8, 8),
                child: Row(
                  children: [
                    Expanded(
                      child: Text(
                        'Commentaires',
                        style: Theme.of(context).textTheme.titleMedium,
                      ),
                    ),
                    IconButton(
                      icon: const Icon(Icons.close_rounded),
                      onPressed: () => Navigator.of(context).pop(),
                    ),
                  ],
                ),
              ),
              const Divider(height: 1, color: AppTheme.border),

              if (state.errorMessage != null)
                Padding(
                  padding: const EdgeInsets.fromLTRB(16, 8, 16, 0),
                  child: Text(
                    state.errorMessage!,
                    style: const TextStyle(
                      color: AppTheme.error,
                      fontSize: 12,
                      fontWeight: FontWeight.w500,
                    ),
                  ),
                ),

              // Liste des commentaires
              Expanded(
                child: state.isLoading
                    ? const Center(child: CircularProgressIndicator())
                    : state.commentaires.isEmpty
                        ? const RhEmptyState(
                            icon: Icons.chat_bubble_outline_rounded,
                            title: 'Aucun commentaire',
                            message: 'Soyez le premier à réagir à cette note.',
                          )
                        : ListView.separated(
                            padding: const EdgeInsets.all(16),
                            itemCount: state.commentaires.length,
                            separatorBuilder: (_, __) =>
                                const SizedBox(height: 12),
                            itemBuilder: (_, i) {
                              final c = state.commentaires[i];
                              final peutSupprimer = c.supprimableParMoi ||
                                  estModerateur ||
                                  (currentCompteId != null &&
                                      c.auteurCompteId == currentCompteId);
                              return _CommentaireTile(
                                commentaire: c,
                                peutSupprimer: peutSupprimer,
                                onDelete: () => ref
                                    .read(commentairesProvider(widget.note.id)
                                        .notifier)
                                    .supprimer(c.id),
                              );
                            },
                          ),
              ),

              const Divider(height: 1, color: AppTheme.border),
              // Barre de saisie
              Padding(
                padding: const EdgeInsets.fromLTRB(12, 8, 12, 12),
                child: Row(
                  children: [
                    Expanded(
                      child: TextField(
                        controller: _controller,
                        textInputAction: TextInputAction.send,
                        minLines: 1,
                        maxLines: 3,
                        onSubmitted: (_) => _envoyer(),
                        decoration: InputDecoration(
                          hintText: 'Ajouter un commentaire…',
                          filled: true,
                          fillColor: AppTheme.surfaceMuted,
                          contentPadding: const EdgeInsets.symmetric(
                            horizontal: 14,
                            vertical: 10,
                          ),
                          border: OutlineInputBorder(
                            borderRadius: BorderRadius.circular(20),
                            borderSide: BorderSide.none,
                          ),
                        ),
                      ),
                    ),
                    const SizedBox(width: 8),
                    IconButton.filled(
                      onPressed: state.isSending ? null : _envoyer,
                      icon: state.isSending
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
        ),
      ),
    );
  }
}

class _CommentaireTile extends StatelessWidget {
  const _CommentaireTile({
    required this.commentaire,
    required this.peutSupprimer,
    required this.onDelete,
  });

  final NoteCommentaire commentaire;
  final bool peutSupprimer;
  final VoidCallback onDelete;

  @override
  Widget build(BuildContext context) {
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Container(
          width: 34,
          height: 34,
          decoration: const BoxDecoration(
            color: AppTheme.primarySurface,
            shape: BoxShape.circle,
          ),
          child: Center(
            child: Text(
              commentaire.initialeAuteur,
              style: const TextStyle(
                color: AppTheme.primary,
                fontWeight: FontWeight.w700,
                fontSize: 13,
              ),
            ),
          ),
        ),
        const SizedBox(width: 10),
        Expanded(
          child: Container(
            padding: const EdgeInsets.all(12),
            decoration: BoxDecoration(
              color: AppTheme.surfaceMuted,
              borderRadius: BorderRadius.circular(12),
            ),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Row(
                  children: [
                    Expanded(
                      child: Text(
                        commentaire.auteurNom,
                        style: const TextStyle(
                          fontWeight: FontWeight.w600,
                          fontSize: 13,
                          color: AppTheme.textPrimary,
                        ),
                      ),
                    ),
                    Text(
                      commentaire.timeAgo,
                      style: const TextStyle(
                        fontSize: 11,
                        color: AppTheme.textTertiary,
                      ),
                    ),
                    if (peutSupprimer) ...[
                      const SizedBox(width: 4),
                      InkWell(
                        onTap: onDelete,
                        borderRadius: BorderRadius.circular(12),
                        child: const Padding(
                          padding: EdgeInsets.all(4),
                          child: Icon(
                            Icons.delete_outline_rounded,
                            size: 16,
                            color: AppTheme.error,
                          ),
                        ),
                      ),
                    ],
                  ],
                ),
                const SizedBox(height: 4),
                Text(
                  commentaire.contenu,
                  style: const TextStyle(
                    fontSize: 13,
                    height: 1.4,
                    color: AppTheme.textPrimary,
                  ),
                ),
              ],
            ),
          ),
        ),
      ],
    );
  }
}
