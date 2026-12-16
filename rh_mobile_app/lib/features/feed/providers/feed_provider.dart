import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/auth/jwt_access_roles.dart';
import '../../../core/network/api_client.dart';
import '../../../core/network/sse_client.dart';
import '../data/feed_repository.dart';
import '../data/note_models.dart';

class FeedState {
  const FeedState({
    this.notes = const [],
    this.isLoading = false,
    this.isRefreshing = false,
    this.errorMessage,
    this.actionError,
    this.categorieSelectionnee,
    this.recherche = '',
  });

  final List<NoteService> notes;
  final bool isLoading;
  final bool isRefreshing;
  final String? errorMessage;
  final String? actionError;
  final String? categorieSelectionnee;
  final String recherche;

  FeedState copyWith({
    List<NoteService>? notes,
    bool? isLoading,
    bool? isRefreshing,
    String? errorMessage,
    bool clearError = false,
    String? actionError,
    bool clearActionError = false,
    String? categorieSelectionnee,
    bool clearCategorie = false,
    String? recherche,
  }) {
    return FeedState(
      notes: notes ?? this.notes,
      isLoading: isLoading ?? this.isLoading,
      isRefreshing: isRefreshing ?? this.isRefreshing,
      errorMessage: clearError ? null : (errorMessage ?? this.errorMessage),
      actionError: clearActionError ? null : (actionError ?? this.actionError),
      categorieSelectionnee: clearCategorie
          ? null
          : (categorieSelectionnee ?? this.categorieSelectionnee),
      recherche: recherche ?? this.recherche,
    );
  }
}

class FeedNotifier extends StateNotifier<FeedState> {
  FeedNotifier(this._repo, {bool autoInit = true}) : super(const FeedState()) {
    if (autoInit) {
      chargerNotes();
      demarrerStreamSse();
    }
  }

  final FeedRepository _repo;
  StreamSubscription<SseEvent>? _sseSub;
  CancelToken? _sseCancelToken;
  Timer? _reconnectTimer;
  int _reconnectAttempts = 0;
  bool _disposed = false;

  Future<void> chargerNotes({bool silent = false}) async {
    if (!silent) {
      state = state.copyWith(isLoading: true, clearError: true);
    }
    try {
      final notes = await _repo.listerNotes(
        categorie: state.categorieSelectionnee,
        recherche: state.recherche,
      );
      if (_disposed) return;
      state = state.copyWith(
        notes: _trierNotes(notes),
        isLoading: false,
        isRefreshing: false,
        clearError: true,
      );
    } catch (_) {
      if (_disposed) return;
      state = state.copyWith(
        isLoading: false,
        isRefreshing: false,
        errorMessage: 'Impossible de charger les notes de service.',
      );
    }
  }

  Future<void> rafraichir() async {
    state = state.copyWith(isRefreshing: true, clearError: true);
    await chargerNotes(silent: true);
  }

  Future<void> setCategorie(String? categorie) async {
    if (categorie == state.categorieSelectionnee) return;
    state = state.copyWith(
      categorieSelectionnee: categorie,
      clearCategorie: categorie == null,
    );
    await chargerNotes();
  }

  Future<void> setRecherche(String recherche) async {
    if (recherche == state.recherche) return;
    state = state.copyWith(recherche: recherche);
    await chargerNotes();
  }

  /// Like / unlike idempotent avec mise à jour optimiste + rollback si erreur.
  Future<void> toggleLike(String noteId) async {
    final index = state.notes.indexWhere((n) => n.id == noteId);
    if (index == -1) return;

    final precedente = state.notes[index];
    final nouveauLike = !precedente.aimeParMoi;
    final nouveauCompteur =
        (precedente.nbLikes + (nouveauLike ? 1 : -1)).clamp(0, 1 << 30);

    final optimiste = precedente.copyWith(
      aimeParMoi: nouveauLike,
      nbLikes: nouveauCompteur,
    );

    _remplacerNote(optimiste);

    try {
      final maj = nouveauLike
          ? await _repo.aimerNote(noteId)
          : await _repo.retirerLikeNote(noteId);
      if (_disposed) return;
      if (maj != null) {
        _remplacerNote(maj);
      }
    } catch (_) {
      if (_disposed) return;
      // Rollback vers l'état précédent
      _remplacerNote(precedente);
      state = state.copyWith(
        actionError: 'Action impossible pour le moment. Veuillez réessayer.',
      );
    }
  }

  Future<void> accuserLecture(String noteId) async {
    final index = state.notes.indexWhere((n) => n.id == noteId);
    if (index == -1) return;

    final precedente = state.notes[index];
    if (precedente.luParMoi) return;

    final optimiste = precedente.copyWith(
      luParMoi: true,
      nbLectures: precedente.nbLectures + 1,
    );
    _remplacerNote(optimiste);

    try {
      final maj = await _repo.accuserLecture(noteId);
      if (_disposed) return;
      if (maj != null) {
        _remplacerNote(maj);
      }
    } catch (_) {
      if (_disposed) return;
      _remplacerNote(precedente);
      state = state.copyWith(
        actionError: 'Impossible d’enregistrer votre accusé de lecture.',
      );
    }
  }

  void incrementerCommentaires(String noteId, int delta) {
    final index = state.notes.indexWhere((n) => n.id == noteId);
    if (index == -1) return;
    final n = state.notes[index];
    _remplacerNote(
      n.copyWith(nbCommentaires: (n.nbCommentaires + delta).clamp(0, 1 << 30)),
    );
  }

  void effacerErreurAction() {
    state = state.copyWith(clearActionError: true);
  }

  void demarrerStreamSse() {
    if (_disposed) return;
    _sseSub?.cancel();
    _sseCancelToken?.cancel();
    _sseCancelToken = CancelToken();

    _sseSub = _repo.ecouterFluxNotes(cancelToken: _sseCancelToken).listen(
      (ev) {
        _reconnectAttempts = 0;
        _traiterEvenementSse(ev);
      },
      onError: (_) => _planifierReconnexion(),
      onDone: () => _planifierReconnexion(),
      cancelOnError: true,
    );
  }

  void _planifierReconnexion() {
    if (_disposed) return;
    _reconnectTimer?.cancel();
    final delaiSec = (2 << _reconnectAttempts.clamp(0, 4)).clamp(2, 30);
    _reconnectAttempts++;
    _reconnectTimer = Timer(Duration(seconds: delaiSec), () {
      if (!_disposed) demarrerStreamSse();
    });
  }

  void _traiterEvenementSse(SseEvent ev) {
    final json = ev.jsonData;
    if (json == null) return;

    final type = (json['type'] ?? ev.event).toString().toUpperCase();
    final payload = json['donnees'] is Map
        ? Map<String, dynamic>.from(json['donnees'] as Map)
        : json;
    final noteId =
        (payload['noteId'] ?? payload['note_id'] ?? payload['id'])?.toString();

    switch (type) {
      case 'NOTE_PUBLIEE':
        final noteMap = payload['note'] is Map
            ? Map<String, dynamic>.from(payload['note'] as Map)
            : payload;
        final contenu = (noteMap['contenu'] ?? noteMap['content'])?.toString();
        if (contenu == null || contenu.trim().isEmpty) {
          chargerNotes(silent: true);
          break;
        }
        final note = NoteService.fromJson(noteMap);
        if (note.id.isNotEmpty) {
          final liste = List<NoteService>.from(state.notes);
          final idx = liste.indexWhere((n) => n.id == note.id);
          if (idx == -1) {
            liste.insert(0, note);
          } else {
            liste[idx] = note;
          }
          state = state.copyWith(notes: _trierNotes(liste));
        }
        break;
      case 'NOTE_ARCHIVEE':
        if (noteId != null) {
          state = state.copyWith(
            notes: state.notes.where((n) => n.id != noteId).toList(),
          );
        }
        break;
      case 'NOTE_LIKE_MAJ':
        if (noteId != null) {
          final idx = state.notes.indexWhere((n) => n.id == noteId);
          if (idx != -1) {
            final nbLikes = payload['nbLikes'] ?? payload['nb_likes'];
            if (nbLikes is num) {
              _remplacerNote(state.notes[idx].copyWith(nbLikes: nbLikes.toInt()));
            }
          }
        }
        break;
      case 'NOTE_COMMENTAIRE_AJOUTE':
        if (noteId != null) {
          final idx = state.notes.indexWhere((n) => n.id == noteId);
          if (idx != -1) {
            final nb = payload['nbCommentaires'] ?? payload['nb_commentaires'];
            final actuel = state.notes[idx];
            _remplacerNote(
              actuel.copyWith(
                nbCommentaires: nb is num ? nb.toInt() : actuel.nbCommentaires + 1,
              ),
            );
          }
        }
        break;
      case 'NOTE_COMMENTAIRE_SUPPRIME':
        if (noteId != null) {
          final idx = state.notes.indexWhere((n) => n.id == noteId);
          if (idx != -1) {
            final nb = payload['nbCommentaires'] ?? payload['nb_commentaires'];
            final actuel = state.notes[idx];
            _remplacerNote(
              actuel.copyWith(
                nbCommentaires: nb is num
                    ? nb.toInt()
                    : (actuel.nbCommentaires - 1).clamp(0, 1 << 30),
              ),
            );
          }
        }
        break;
    }
  }

  void _remplacerNote(NoteService note) {
    final liste = List<NoteService>.from(state.notes);
    final idx = liste.indexWhere((n) => n.id == note.id);
    if (idx != -1) {
      liste[idx] = note;
      state = state.copyWith(notes: liste);
    }
  }

  List<NoteService> _trierNotes(List<NoteService> notes) {
    final copie = List<NoteService>.from(notes);
    copie.sort((a, b) {
      if (a.epinglee != b.epinglee) return a.epinglee ? -1 : 1;
      return b.creeLe.compareTo(a.creeLe);
    });
    return copie;
  }

  @override
  void dispose() {
    _disposed = true;
    _reconnectTimer?.cancel();
    _sseSub?.cancel();
    _sseCancelToken?.cancel('FeedNotifier disposed');
    super.dispose();
  }
}

final feedProvider = StateNotifierProvider<FeedNotifier, FeedState>((ref) {
  return FeedNotifier(ref.watch(feedRepositoryProvider));
});

class CommentairesState {
  const CommentairesState({
    this.commentaires = const [],
    this.isLoading = false,
    this.isSending = false,
    this.errorMessage,
  });

  final List<NoteCommentaire> commentaires;
  final bool isLoading;
  final bool isSending;
  final String? errorMessage;

  CommentairesState copyWith({
    List<NoteCommentaire>? commentaires,
    bool? isLoading,
    bool? isSending,
    String? errorMessage,
    bool clearError = false,
  }) {
    return CommentairesState(
      commentaires: commentaires ?? this.commentaires,
      isLoading: isLoading ?? this.isLoading,
      isSending: isSending ?? this.isSending,
      errorMessage: clearError ? null : (errorMessage ?? this.errorMessage),
    );
  }
}

class CommentairesNotifier extends StateNotifier<CommentairesState> {
  CommentairesNotifier(this._repo, this._ref, this.noteId)
      : super(const CommentairesState()) {
    charger();
  }

  final FeedRepository _repo;
  final Ref _ref;
  final String noteId;

  Future<void> charger() async {
    state = state.copyWith(isLoading: true, clearError: true);
    try {
      final list = await _repo.listerCommentaires(noteId);
      if (!mounted) return;
      state = state.copyWith(commentaires: list, isLoading: false);
    } catch (_) {
      if (!mounted) return;
      state = state.copyWith(
        isLoading: false,
        errorMessage: 'Impossible de charger les commentaires.',
      );
    }
  }

  Future<bool> ajouter(String contenu) async {
    final texte = contenu.trim();
    if (texte.isEmpty || state.isSending) return false;
    state = state.copyWith(isSending: true, clearError: true);
    try {
      final nouveau = await _repo.ajouterCommentaire(noteId, texte);
      if (!mounted) return false;
      state = state.copyWith(
        commentaires: [...state.commentaires, nouveau],
        isSending: false,
      );
      _ref.read(feedProvider.notifier).incrementerCommentaires(noteId, 1);
      return true;
    } catch (_) {
      if (!mounted) return false;
      state = state.copyWith(
        isSending: false,
        errorMessage: 'Échec de l’envoi du commentaire.',
      );
      return false;
    }
  }

  Future<void> supprimer(String commentId) async {
    final precedente = state.commentaires;
    state = state.copyWith(
      commentaires: precedente.where((c) => c.id != commentId).toList(),
      clearError: true,
    );
    try {
      await _repo.supprimerCommentaire(noteId, commentId);
      if (!mounted) return;
      _ref.read(feedProvider.notifier).incrementerCommentaires(noteId, -1);
    } catch (_) {
      if (!mounted) return;
      state = state.copyWith(
        commentaires: precedente,
        errorMessage: 'Impossible de supprimer ce commentaire.',
      );
    }
  }
}

final currentCompteIdProvider = FutureProvider.autoDispose<String?>((ref) async {
  final token = await ref.watch(secureTokenStorageProvider).readAccessToken();
  return JwtAccessRoles.compteId(token);
});

final commentairesProvider = StateNotifierProvider.autoDispose
    .family<CommentairesNotifier, CommentairesState, String>((ref, noteId) {
  return CommentairesNotifier(
    ref.watch(feedRepositoryProvider),
    ref,
    noteId,
  );
});
