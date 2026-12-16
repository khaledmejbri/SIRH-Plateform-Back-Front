import 'package:flutter/material.dart';

import '../../../core/theme/app_theme.dart';

/// Catégories officielles des notes de service (ADR-M03-M11).
enum CategorieNote {
  generale('GENERALE', 'Générale'),
  rh('RH', 'RH'),
  securite('SECURITE', 'Sécurité'),
  evenement('EVENEMENT', 'Évènement'),
  direction('DIRECTION', 'Direction');

  const CategorieNote(this.code, this.libelle);

  final String code;
  final String libelle;

  static CategorieNote depuisCode(String? brut) {
    final upper = (brut ?? '').trim().toUpperCase();
    for (final c in CategorieNote.values) {
      if (c.code == upper) return c;
    }
    return CategorieNote.generale;
  }

  Color get couleur => switch (this) {
        CategorieNote.generale => AppTheme.textSecondary,
        CategorieNote.rh => AppTheme.primaryDark,
        CategorieNote.securite => AppTheme.errorDark,
        CategorieNote.evenement => AppTheme.accent,
        CategorieNote.direction => AppTheme.warning,
      };

  Color get couleurFond => switch (this) {
        CategorieNote.generale => AppTheme.surfaceMuted,
        CategorieNote.rh => AppTheme.primarySurface,
        CategorieNote.securite => AppTheme.errorSurface,
        CategorieNote.evenement => AppTheme.accentSurface,
        CategorieNote.direction => AppTheme.warningSurface,
      };
}

/// Note de service dynamique (M03).
class NoteService {
  const NoteService({
    required this.id,
    this.numero,
    required this.titre,
    required this.contenu,
    required this.categorie,
    this.statut = 'PUBLIEE',
    this.epinglee = false,
    this.accuseLectureRequis = false,
    this.aImage = false,
    this.auteurCompteId,
    required this.auteurNom,
    required this.auteurRole,
    this.nbLikes = 0,
    this.nbCommentaires = 0,
    this.nbLectures = 0,
    this.aimeParMoi = false,
    this.luParMoi = false,
    required this.creeLe,
  });

  final String id;
  final String? numero;
  final String titre;
  final String contenu;
  final CategorieNote categorie;
  final String statut;
  final bool epinglee;
  final bool accuseLectureRequis;
  final bool aImage;
  final String? auteurCompteId;
  final String auteurNom;
  final String auteurRole;
  final int nbLikes;
  final int nbCommentaires;
  final int nbLectures;
  final bool aimeParMoi;
  final bool luParMoi;
  final DateTime creeLe;

  String get timeAgo {
    final diff = DateTime.now().difference(creeLe);
    if (diff.inDays > 0) return '${diff.inDays}j';
    if (diff.inHours > 0) return '${diff.inHours}h';
    if (diff.inMinutes > 0) return '${diff.inMinutes}m';
    return "À l'instant";
  }

  String get initialeAuteur {
    final trimmed = auteurNom.trim();
    return trimmed.isNotEmpty ? trimmed[0].toUpperCase() : '?';
  }

  NoteService copyWith({
    String? numero,
    String? titre,
    String? contenu,
    CategorieNote? categorie,
    String? statut,
    bool? epinglee,
    bool? accuseLectureRequis,
    bool? aImage,
    int? nbLikes,
    int? nbCommentaires,
    int? nbLectures,
    bool? aimeParMoi,
    bool? luParMoi,
  }) {
    return NoteService(
      id: id,
      numero: numero ?? this.numero,
      titre: titre ?? this.titre,
      contenu: contenu ?? this.contenu,
      categorie: categorie ?? this.categorie,
      statut: statut ?? this.statut,
      epinglee: epinglee ?? this.epinglee,
      accuseLectureRequis: accuseLectureRequis ?? this.accuseLectureRequis,
      aImage: aImage ?? this.aImage,
      auteurCompteId: auteurCompteId,
      auteurNom: auteurNom,
      auteurRole: auteurRole,
      nbLikes: nbLikes ?? this.nbLikes,
      nbCommentaires: nbCommentaires ?? this.nbCommentaires,
      nbLectures: nbLectures ?? this.nbLectures,
      aimeParMoi: aimeParMoi ?? this.aimeParMoi,
      luParMoi: luParMoi ?? this.luParMoi,
      creeLe: creeLe,
    );
  }

  factory NoteService.fromJson(Map<String, dynamic> j) {
    final dateBrute = _str(j, ['publieeLe', 'publiee_le', 'creeLe', 'cree_le', 'createdAt', 'created_at']);
    final parsedDate = dateBrute != null ? DateTime.tryParse(dateBrute) : null;
    final dateLocale = parsedDate != null
        ? (parsedDate.isUtc ? parsedDate.toLocal() : parsedDate)
        : DateTime.now();

    final imageUrl = _str(j, ['imageUrl', 'image_url', 'imageObjetMinio', 'image_objet_minio']);
    final hasImageFlag = _bool(j, ['aImage', 'a_image', 'hasImage', 'has_image']);

    return NoteService(
      id: _str(j, ['id', 'noteId', 'note_id']) ?? '',
      numero: _str(j, ['numero']),
      titre: _str(j, ['titre', 'title']) ?? '',
      contenu: _str(j, ['contenu', 'content']) ?? '',
      categorie: CategorieNote.depuisCode(_str(j, ['categorie', 'category'])),
      statut: (_str(j, ['statut', 'status']) ?? 'PUBLIEE').toUpperCase(),
      epinglee: _bool(j, ['epinglee', 'pinned']) ?? false,
      accuseLectureRequis: _bool(j, ['accuseLectureRequis', 'accuse_lecture_requis']) ?? false,
      aImage: hasImageFlag ?? (imageUrl != null && imageUrl.isNotEmpty),
      auteurCompteId: _str(j, ['auteurCompteId', 'auteur_compte_id']),
      auteurNom: _str(j, ['auteurNom', 'auteur_nom', 'authorName']) ?? 'Direction RH',
      auteurRole: _str(j, ['auteurRole', 'auteur_role', 'authorRole']) ?? 'RH',
      nbLikes: _int(j, ['nbLikes', 'nb_likes', 'likes']) ?? 0,
      nbCommentaires: _int(j, ['nbCommentaires', 'nb_commentaires', 'commentCount']) ?? 0,
      nbLectures: _int(j, ['nbLectures', 'nb_lectures']) ?? 0,
      aimeParMoi: _bool(j, ['aimeParMoi', 'aime_par_moi', 'likedByMe', 'isLiked']) ?? false,
      luParMoi: _bool(j, ['luParMoi', 'lu_par_moi', 'accuseLectureFait', 'readByMe']) ?? false,
      creeLe: dateLocale,
    );
  }
}

/// Commentaire d'un collaborateur sur une note de service.
class NoteCommentaire {
  const NoteCommentaire({
    required this.id,
    required this.noteId,
    this.auteurCompteId,
    required this.auteurNom,
    required this.auteurRole,
    required this.contenu,
    required this.creeLe,
    this.supprimableParMoi = false,
  });

  final String id;
  final String noteId;
  final String? auteurCompteId;
  final String auteurNom;
  final String auteurRole;
  final String contenu;
  final DateTime creeLe;
  final bool supprimableParMoi;

  String get timeAgo {
    final diff = DateTime.now().difference(creeLe);
    if (diff.inDays > 0) return '${diff.inDays}j';
    if (diff.inHours > 0) return '${diff.inHours}h';
    if (diff.inMinutes > 0) return '${diff.inMinutes}m';
    return "À l'instant";
  }

  String get initialeAuteur {
    final trimmed = auteurNom.trim();
    return trimmed.isNotEmpty ? trimmed[0].toUpperCase() : '?';
  }

  factory NoteCommentaire.fromJson(Map<String, dynamic> j) {
    final dateBrute = _str(j, ['creeLe', 'cree_le', 'createdAt', 'created_at']);
    final parsedDate = dateBrute != null ? DateTime.tryParse(dateBrute) : null;
    final dateLocale = parsedDate != null
        ? (parsedDate.isUtc ? parsedDate.toLocal() : parsedDate)
        : DateTime.now();

    return NoteCommentaire(
      id: _str(j, ['id', 'commentId', 'comment_id']) ?? '',
      noteId: _str(j, ['noteId', 'note_id']) ?? '',
      auteurCompteId: _str(j, ['auteurCompteId', 'auteur_compte_id']),
      auteurNom: _str(j, ['auteurNom', 'auteur_nom', 'authorName']) ?? 'Collaborateur',
      auteurRole: _str(j, ['auteurRole', 'auteur_role', 'authorRole']) ?? 'COLLABORATEUR',
      contenu: _str(j, ['contenu', 'content']) ?? '',
      creeLe: dateLocale,
      supprimableParMoi: _bool(j, ['supprimableParMoi', 'supprimable_par_moi', 'canDelete']) ?? false,
    );
  }
}

String? _str(Map<String, dynamic> j, List<String> keys) {
  for (final k in keys) {
    final v = j[k];
    if (v != null) {
      final s = v.toString().trim();
      if (s.isNotEmpty) return s;
    }
  }
  return null;
}

int? _int(Map<String, dynamic> j, List<String> keys) {
  for (final k in keys) {
    final v = j[k];
    if (v is int) return v;
    if (v is num) return v.toInt();
    if (v is String) {
      final p = int.tryParse(v);
      if (p != null) return p;
    }
  }
  return null;
}

bool? _bool(Map<String, dynamic> j, List<String> keys) {
  for (final k in keys) {
    final v = j[k];
    if (v is bool) return v;
    if (v is String) {
      if (v.toLowerCase() == 'true') return true;
      if (v.toLowerCase() == 'false') return false;
    }
  }
  return null;
}
