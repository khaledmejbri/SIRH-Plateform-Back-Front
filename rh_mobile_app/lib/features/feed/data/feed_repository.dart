import 'dart:typed_data';

import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/constants/api_constants.dart';
import '../../../core/network/api_client.dart';
import '../../../core/network/sse_client.dart';
import '../../workflow/data/uuid_v4.dart';
import 'note_models.dart';

/// Accès API M03 Notes de service (`svc-engagement` via gateway).
class FeedRepository {
  FeedRepository(this._dio);

  final Dio _dio;

  Future<List<NoteService>> listerNotes({
    String? categorie,
    String? recherche,
    int page = 0,
    int size = 20,
  }) async {
    final params = <String, dynamic>{
      'page': page,
      'taille': size,
    };
    if (categorie != null && categorie.isNotEmpty) {
      params['categorie'] = categorie;
    }
    if (recherche != null && recherche.trim().isNotEmpty) {
      params['q'] = recherche.trim();
    }

    final response = await _dio.get<dynamic>(
      ApiConstants.notes,
      queryParameters: params,
    );

    final raw = response.data;
    final List<dynamic> items;
    if (raw is List) {
      items = raw;
    } else if (raw is Map<String, dynamic>) {
      items = (raw['contenu'] as List<dynamic>?) ??
          (raw['content'] as List<dynamic>?) ??
          (raw['items'] as List<dynamic>?) ??
          const [];
    } else {
      items = const [];
    }

    return items
        .whereType<Map>()
        .map((e) => NoteService.fromJson(Map<String, dynamic>.from(e)))
        .toList();
  }

  Future<NoteService?> aimerNote(String noteId) async {
    final response = await _dio.put<dynamic>('${ApiConstants.notes}/$noteId/like');
    if (response.data is Map) {
      return NoteService.fromJson(Map<String, dynamic>.from(response.data as Map));
    }
    return null;
  }

  Future<NoteService?> retirerLikeNote(String noteId) async {
    final response = await _dio.delete<dynamic>('${ApiConstants.notes}/$noteId/like');
    if (response.data is Map) {
      return NoteService.fromJson(Map<String, dynamic>.from(response.data as Map));
    }
    return null;
  }

  Future<NoteService?> accuserLecture(String noteId) async {
    final response = await _dio.put<dynamic>('${ApiConstants.notes}/$noteId/lecture');
    if (response.data is Map) {
      return NoteService.fromJson(Map<String, dynamic>.from(response.data as Map));
    }
    return null;
  }

  Future<List<NoteCommentaire>> listerCommentaires(String noteId) async {
    final response = await _dio.get<dynamic>(
      '${ApiConstants.notes}/$noteId/commentaires',
    );
    final raw = response.data;
    final List<dynamic> items;
    if (raw is List) {
      items = raw;
    } else if (raw is Map<String, dynamic>) {
      items = (raw['contenu'] as List<dynamic>?) ??
          (raw['content'] as List<dynamic>?) ??
          (raw['items'] as List<dynamic>?) ??
          const [];
    } else {
      items = const [];
    }

    return items
        .whereType<Map>()
        .map((e) => NoteCommentaire.fromJson(Map<String, dynamic>.from(e)))
        .toList();
  }

  Future<NoteCommentaire> ajouterCommentaire(
    String noteId,
    String contenu, {
    String? idempotencyKey,
  }) async {
    final cle = idempotencyKey ?? genererUuidV4();
    final response = await _dio.post<dynamic>(
      '${ApiConstants.notes}/$noteId/commentaires',
      data: {'contenu': contenu.trim()},
      options: Options(headers: {'Idempotency-Key': cle}),
    );
    return NoteCommentaire.fromJson(
      Map<String, dynamic>.from(response.data as Map),
    );
  }

  Future<void> supprimerCommentaire(String noteId, String commentId) async {
    await _dio.delete<void>(
      '${ApiConstants.notes}/$noteId/commentaires/$commentId',
    );
  }

  Future<Uint8List> chargerImageBytes(String noteId) async {
    final response = await _dio.get<List<int>>(
      '${ApiConstants.notes}/$noteId/image',
      options: Options(responseType: ResponseType.bytes),
    );
    return Uint8List.fromList(response.data ?? const []);
  }

  Stream<SseEvent> ecouterFluxNotes({CancelToken? cancelToken}) {
    return ouvrirFluxSse(
      dio: _dio,
      path: '${ApiConstants.notes}/stream',
      cancelToken: cancelToken,
    );
  }
}

final feedRepositoryProvider = Provider<FeedRepository>((ref) {
  return FeedRepository(ref.watch(dioProvider));
});
