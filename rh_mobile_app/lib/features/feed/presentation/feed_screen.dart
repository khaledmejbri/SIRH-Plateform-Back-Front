import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/theme/app_theme.dart';
import '../../../core/widgets/notification_action.dart';
import '../../../core/widgets/rh_ui.dart';
import '../data/feed_repository.dart';
import '../data/note_models.dart';
import '../providers/feed_provider.dart';
import 'commentaires_sheet.dart';

/// Fil dynamique des notes de service (M03).
class FeedScreen extends ConsumerStatefulWidget {
  const FeedScreen({super.key});

  @override
  ConsumerState<FeedScreen> createState() => _FeedScreenState();
}

class _FeedScreenState extends ConsumerState<FeedScreen> {
  bool _modeRecherche = false;
  final _searchController = TextEditingController();

  @override
  void dispose() {
    _searchController.dispose();
    super.dispose();
  }

  void _toggleRecherche() {
    setState(() {
      _modeRecherche = !_modeRecherche;
      if (!_modeRecherche) {
        _searchController.clear();
        ref.read(feedProvider.notifier).setRecherche('');
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(feedProvider);

    ref.listen<String?>(
      feedProvider.select((s) => s.actionError),
      (_, err) {
        if (err != null && mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(content: Text(err)),
          );
          ref.read(feedProvider.notifier).effacerErreurAction();
        }
      },
    );

    return Scaffold(
      backgroundColor: AppTheme.background,
      appBar: AppBar(
        backgroundColor: AppTheme.surface,
        title: _modeRecherche
            ? TextField(
                controller: _searchController,
                autofocus: true,
                textInputAction: TextInputAction.search,
                onSubmitted: (v) =>
                    ref.read(feedProvider.notifier).setRecherche(v),
                onChanged: (v) =>
                    ref.read(feedProvider.notifier).setRecherche(v),
                decoration: const InputDecoration(
                  hintText: 'Rechercher une note…',
                  border: InputBorder.none,
                  enabledBorder: InputBorder.none,
                  focusedBorder: InputBorder.none,
                  contentPadding: EdgeInsets.zero,
                ),
              )
            : const Text('Actualités RH'),
        actions: [
          IconButton(
            icon: Icon(
              _modeRecherche ? Icons.close_rounded : Icons.search_rounded,
            ),
            tooltip: _modeRecherche ? 'Fermer la recherche' : 'Rechercher',
            onPressed: _toggleRecherche,
          ),
          const NotificationActionBadge(),
        ],
      ),
      body: Column(
        children: [
          // Filtres par catégorie
          Container(
            color: AppTheme.surface,
            padding: const EdgeInsets.symmetric(vertical: 8),
            child: SingleChildScrollView(
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.symmetric(horizontal: 16),
              child: Row(
                children: [
                  _FiltreChip(
                    label: 'Toutes',
                    selected: state.categorieSelectionnee == null,
                    onTap: () =>
                        ref.read(feedProvider.notifier).setCategorie(null),
                  ),
                  const SizedBox(width: 8),
                  for (final cat in CategorieNote.values) ...[
                    _FiltreChip(
                      label: cat.libelle,
                      selected: state.categorieSelectionnee == cat.code,
                      onTap: () =>
                          ref.read(feedProvider.notifier).setCategorie(cat.code),
                    ),
                    const SizedBox(width: 8),
                  ],
                ],
              ),
            ),
          ),
          const Divider(height: 1, color: AppTheme.border),

          Expanded(
            child: _buildBody(context, state),
          ),
        ],
      ),
    );
  }

  Widget _buildBody(BuildContext context, FeedState state) {
    if (state.isLoading && state.notes.isEmpty) {
      return const Center(child: CircularProgressIndicator());
    }

    if (state.errorMessage != null && state.notes.isEmpty) {
      return RhEmptyState(
        icon: Icons.cloud_off_rounded,
        title: 'Chargement impossible',
        message: state.errorMessage!,
        action: FilledButton(
          onPressed: () => ref.read(feedProvider.notifier).chargerNotes(),
          child: const Text('Réessayer'),
        ),
      );
    }

    if (state.notes.isEmpty) {
      return RefreshIndicator(
        onRefresh: () => ref.read(feedProvider.notifier).rafraichir(),
        color: AppTheme.primary,
        child: ListView(
          children: const [
            SizedBox(height: 80),
            RhEmptyState(
              icon: Icons.newspaper_rounded,
              title: 'Aucune note de service',
              message: 'Les actualités et annonces RH apparaîtront ici.',
            ),
          ],
        ),
      );
    }

    return RefreshIndicator(
      onRefresh: () => ref.read(feedProvider.notifier).rafraichir(),
      color: AppTheme.primary,
      child: ListView.separated(
        padding: const EdgeInsets.all(16),
        itemCount: state.notes.length,
        separatorBuilder: (_, __) => const SizedBox(height: 12),
        itemBuilder: (_, i) => PostCard(post: state.notes[i]),
      ),
    );
  }
}

class _FiltreChip extends StatelessWidget {
  const _FiltreChip({
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return ChoiceChip(
      label: Text(label),
      selected: selected,
      onSelected: (_) => onTap(),
      selectedColor: AppTheme.primarySurface,
      backgroundColor: AppTheme.surfaceMuted,
      labelStyle: TextStyle(
        color: selected ? AppTheme.primaryDark : AppTheme.textSecondary,
        fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
        fontSize: 13,
      ),
      side: BorderSide(
        color: selected ? AppTheme.primary : AppTheme.border,
        width: 0.8,
      ),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(20)),
      showCheckmark: false,
    );
  }
}

/// Carte de note de service fidèle au design épuré d'origine.
class PostCard extends ConsumerWidget {
  const PostCard({super.key, required this.post});

  final NoteService post;

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return Container(
      decoration: BoxDecoration(
        color: AppTheme.surface,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(
          color: post.epinglee ? AppTheme.primaryLight : AppTheme.border,
          width: post.epinglee ? 1.0 : 0.5,
        ),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          // Header
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 12),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Container(
                  width: 40,
                  height: 40,
                  decoration: const BoxDecoration(
                    color: AppTheme.primarySurface,
                    shape: BoxShape.circle,
                  ),
                  child: Center(
                    child: Text(
                      post.initialeAuteur,
                      style: const TextStyle(
                        color: AppTheme.primary,
                        fontWeight: FontWeight.w700,
                        fontSize: 16,
                      ),
                    ),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        post.auteurNom,
                        style: const TextStyle(
                          fontWeight: FontWeight.w600,
                          fontSize: 14,
                          color: AppTheme.textPrimary,
                        ),
                      ),
                      Text(
                        '${post.auteurRole} · ${post.timeAgo}',
                        style: const TextStyle(
                          fontSize: 12,
                          color: AppTheme.textSecondary,
                        ),
                      ),
                    ],
                  ),
                ),
                Wrap(
                  spacing: 6,
                  crossAxisAlignment: WrapCrossAlignment.center,
                  children: [
                    if (post.epinglee)
                      Container(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 8,
                          vertical: 3,
                        ),
                        decoration: BoxDecoration(
                          color: AppTheme.primarySurface,
                          borderRadius: BorderRadius.circular(12),
                        ),
                        child: const Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Icon(
                              Icons.push_pin_rounded,
                              size: 12,
                              color: AppTheme.primaryDark,
                            ),
                            SizedBox(width: 3),
                            Text(
                              'Épinglée',
                              style: TextStyle(
                                fontSize: 11,
                                fontWeight: FontWeight.w600,
                                color: AppTheme.primaryDark,
                              ),
                            ),
                          ],
                        ),
                      ),
                    Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 8,
                        vertical: 3,
                      ),
                      decoration: BoxDecoration(
                        color: post.categorie.couleurFond,
                        borderRadius: BorderRadius.circular(12),
                      ),
                      child: Text(
                        post.categorie.libelle,
                        style: TextStyle(
                          fontSize: 11,
                          fontWeight: FontWeight.w600,
                          color: post.categorie.couleur,
                        ),
                      ),
                    ),
                  ],
                ),
              ],
            ),
          ),

          // Titre
          if (post.titre.isNotEmpty)
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 0, 16, 6),
              child: Text(
                post.titre,
                style: const TextStyle(
                  fontSize: 15,
                  fontWeight: FontWeight.w700,
                  color: AppTheme.textPrimary,
                ),
              ),
            ),

          // Contenu
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 0, 16, 12),
            child: Text(
              post.contenu,
              style: const TextStyle(
                fontSize: 14,
                height: 1.5,
                color: AppTheme.textPrimary,
              ),
            ),
          ),

          // Image authentifiée (si présente)
          if (post.aImage) _NoteAuthImage(noteId: post.id),

          // Barre d'actions
          Padding(
            padding: const EdgeInsets.fromLTRB(8, 4, 8, 8),
            child: Row(
              children: [
                _ActionBtn(
                  icon: post.aimeParMoi
                      ? Icons.favorite_rounded
                      : Icons.favorite_outline_rounded,
                  label: '${post.nbLikes}',
                  color:
                      post.aimeParMoi ? AppTheme.error : AppTheme.textSecondary,
                  onTap: () =>
                      ref.read(feedProvider.notifier).toggleLike(post.id),
                ),
                _ActionBtn(
                  icon: Icons.chat_bubble_outline_rounded,
                  label: '${post.nbCommentaires}',
                  color: AppTheme.textSecondary,
                  onTap: () => showModalBottomSheet<void>(
                    context: context,
                    isScrollControlled: true,
                    backgroundColor: AppTheme.surface,
                    shape: const RoundedRectangleBorder(
                      borderRadius:
                          BorderRadius.vertical(top: Radius.circular(20)),
                    ),
                    builder: (_) => CommentairesSheet(note: post),
                  ),
                ),
                const Spacer(),
                if (post.accuseLectureRequis)
                  post.luParMoi
                      ? Container(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 10,
                            vertical: 6,
                          ),
                          decoration: BoxDecoration(
                            color: AppTheme.successSurface,
                            borderRadius: BorderRadius.circular(16),
                          ),
                          child: const Row(
                            mainAxisSize: MainAxisSize.min,
                            children: [
                              Icon(
                                Icons.check_circle_rounded,
                                size: 15,
                                color: AppTheme.success,
                              ),
                              SizedBox(width: 4),
                              Text(
                                'Lu',
                                style: TextStyle(
                                  fontSize: 12,
                                  fontWeight: FontWeight.w600,
                                  color: AppTheme.success,
                                ),
                              ),
                            ],
                          ),
                        )
                      : TextButton.icon(
                          onPressed: () => ref
                              .read(feedProvider.notifier)
                              .accuserLecture(post.id),
                          icon: const Icon(Icons.done_all_rounded, size: 16),
                          label: const Text("J'ai lu"),
                          style: TextButton.styleFrom(
                            foregroundColor: AppTheme.primaryDark,
                            backgroundColor: AppTheme.primarySurface,
                            padding: const EdgeInsets.symmetric(
                              horizontal: 12,
                              vertical: 6,
                            ),
                            minimumSize: Size.zero,
                            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                            textStyle: const TextStyle(
                              fontSize: 12,
                              fontWeight: FontWeight.w600,
                            ),
                          ),
                        ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _NoteAuthImage extends ConsumerStatefulWidget {
  const _NoteAuthImage({required this.noteId});

  final String noteId;

  @override
  ConsumerState<_NoteAuthImage> createState() => _NoteAuthImageState();
}

class _NoteAuthImageState extends ConsumerState<_NoteAuthImage> {
  Future<Uint8List>? _future;

  @override
  void initState() {
    super.initState();
    _future = ref.read(feedRepositoryProvider).chargerImageBytes(widget.noteId);
  }

  @override
  void didUpdateWidget(covariant _NoteAuthImage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.noteId != widget.noteId) {
      _future =
          ref.read(feedRepositoryProvider).chargerImageBytes(widget.noteId);
    }
  }

  @override
  Widget build(BuildContext context) {
    return FutureBuilder<Uint8List>(
      future: _future,
      builder: (context, snapshot) {
        if (snapshot.connectionState == ConnectionState.waiting) {
          return Container(
            height: 180,
            margin: const EdgeInsets.only(bottom: 8),
            color: AppTheme.surfaceMuted,
            child: const Center(child: CircularProgressIndicator(strokeWidth: 2)),
          );
        }
        final bytes = snapshot.data;
        if (snapshot.hasError || bytes == null || bytes.isEmpty) {
          return const SizedBox.shrink();
        }
        return Padding(
          padding: const EdgeInsets.only(bottom: 8),
          child: Image.memory(
            bytes,
            width: double.infinity,
            height: 200,
            fit: BoxFit.cover,
          ),
        );
      },
    );
  }
}

class _ActionBtn extends StatelessWidget {
  const _ActionBtn({
    required this.icon,
    required this.label,
    required this.color,
    required this.onTap,
  });

  final IconData icon;
  final String label;
  final Color color;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(8),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
        child: Row(
          children: [
            Icon(icon, size: 18, color: color),
            const SizedBox(width: 5),
            Text(
              label,
              style: TextStyle(
                color: color,
                fontWeight: FontWeight.w500,
                fontSize: 13,
              ),
            ),
          ],
        ),
      ),
    );
  }
}
