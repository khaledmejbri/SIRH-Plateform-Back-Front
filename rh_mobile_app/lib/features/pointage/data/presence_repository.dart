import 'package:dio/dio.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/constants/api_constants.dart';
import '../../../core/format/formats.dart';
import '../../../core/network/api_client.dart';
import 'fenetre_du_jour.dart';
import 'journee_models.dart';
import 'politique_pointage_mobile.dart';
import 'presence_models.dart';

final presenceRepositoryProvider = Provider<PresenceRepository>((ref) {
  return PresenceRepository(ref.watch(dioProvider));
});

class PresenceRepository {
  PresenceRepository(this._dio);

  final Dio _dio;

  static String get _mobileBase => ApiConstants.presenceMobile;
  static String get _adminBase => ApiConstants.presenceAdmin;

  /// POST pointage collaborateur — HTTP 200 même pour `REJETE_*`.
  Future<PointageResult> creerPointage(PointageRequest request) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '$_mobileBase/pointages',
      data: request.toJson(),
    );
    return PointageResult.fromJson(res.data ?? const {});
  }

  /// Fenêtre de pointage du jour du site scanné (le QR est dans le corps, jamais dans l'URL).
  /// 422 `QR_INVALIDE` si la signature est mauvaise (aucun pointage enregistré).
  Future<FenetreDuJour> fenetreDuJour(String qrToken) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '$_mobileBase/fenetre-du-jour',
      data: {'qr_token': qrToken},
    );
    return FenetreDuJour.fromJson(res.data ?? const {});
  }

  /// Politique effective de pointage (D-P44).
  /// Non bloquant : renvoie [PolitiquePointageMobile.standard] en cas d'erreur réseau ou HTTP.
  Future<PolitiquePointageMobile> fetchPolitiqueEffective({String? siteId}) async {
    try {
      final siteTrim = siteId?.trim();
      final res = await _dio.get<dynamic>(
        '$_mobileBase/politique-effective',
        queryParameters: {
          if (siteTrim != null && siteTrim.isNotEmpty) 'siteId': siteTrim,
        },
      );
      final data = res.data;
      if (data is Map) {
        return PolitiquePointageMobile.fromJson(Map<String, dynamic>.from(data));
      }
      return PolitiquePointageMobile.standard;
    } catch (_) {
      return PolitiquePointageMobile.standard;
    }
  }

  /// Historique personnel (soi).
  Future<List<PointageHistoriqueItem>> mesPointages({
    int page = 0,
    int size = 20,
  }) async {
    final res = await _dio.get<dynamic>(
      '$_mobileBase/pointages/me',
      queryParameters: {'page': page, 'size': size},
    );
    return _parseList(res.data, PointageHistoriqueItem.fromJson);
  }

  /// Période par défaut de « Mes pointages » : les 31 derniers jours, aujourd'hui compris (D-P17.g).
  static Map<String, String> periode31Jours([DateTime? maintenant]) {
    final fin = maintenant ?? DateTime.now();
    final debut = DateTime(fin.year, fin.month, fin.day).subtract(const Duration(days: 30));
    return {'du': formatDateApi(debut), 'au': formatDateApi(fin)};
  }

  /// Mes journées de présence (C6), plus récentes d'abord. Identité lue dans le jeton côté serveur.
  Future<List<JourneePresence>> mesJournees() async {
    final res = await _dio.get<dynamic>(
      '$_mobileBase/pointages/me/journees',
      queryParameters: periode31Jours(),
    );
    return _parseList(res.data, JourneePresence.fromJson);
  }

  /// Ma synthèse de présence sur la même période (C6).
  Future<SynthesePresence> maSynthese() async {
    final res = await _dio.get<dynamic>(
      '$_mobileBase/pointages/me/synthese',
      queryParameters: periode31Jours(),
    );
    final data = res.data;
    return data is Map ? SynthesePresence.fromJson(Map<String, dynamic>.from(data)) : const SynthesePresence();
  }

  /// Présence d'un membre de l'équipe (C7) : 403 `HORS_PERIMETRE`, 503 `REFERENTIEL_INDISPONIBLE`.
  Future<PresenceEquipe> presenceEquipe(String collaborateurId) async {
    final res = await _dio.get<dynamic>(
      '$_mobileBase/equipe/$collaborateurId',
      queryParameters: periode31Jours(),
    );
    final data = res.data;
    return data is Map ? PresenceEquipe.fromJson(Map<String, dynamic>.from(data)) : const PresenceEquipe();
  }

  /// Liste paginée des pointages de l'équipe D-H03 du valideur (E7).
  Future<PointagesEquipePage> pointagesEquipe({
    String? du,
    String? au,
    String? q,
    String? collaborateurId,
    String? siteId,
    int page = 0,
    int size = 20,
  }) async {
    final qTrim = q?.trim();
    final res = await _dio.get<dynamic>(
      '$_mobileBase/equipe/pointages',
      queryParameters: {
        if (du != null && du.isNotEmpty) 'du': du,
        if (au != null && au.isNotEmpty) 'au': au,
        if (qTrim != null && qTrim.isNotEmpty) 'q': qTrim,
        if (collaborateurId != null && collaborateurId.isNotEmpty)
          'collaborateur_id': collaborateurId,
        if (siteId != null && siteId.isNotEmpty) 'site_id': siteId,
        'page': page,
        'size': size,
      },
    );
    final data = res.data;
    return data is Map
        ? PointagesEquipePage.fromJson(Map<String, dynamic>.from(data))
        : const PointagesEquipePage();
  }

  /// Détail d'un pointage manuel (C5) : demandeur ou valideur seulement (403 `HORS_PERIMETRE`).
  Future<DemandeManuelleDetail> detailDemandeManuelle(String id) async {
    final res = await _dio.get<Map<String, dynamic>>('$_mobileBase/demandes-manuelles/$id');
    return DemandeManuelleDetail.fromJson(res.data ?? const {});
  }

  /// Liste sites (RH | ADMIN | DIRECTION lecture).
  Future<List<PresenceSite>> listerSites({int page = 0, int size = 50}) async {
    final res = await _dio.get<dynamic>(
      '$_adminBase/sites',
      queryParameters: {'page': page, 'size': size},
    );
    return _parseList(res.data, PresenceSite.fromJson);
  }

  /// Pose GPS du site (appareil RH/ADMIN).
  Future<PresenceSite> enregistrerEmplacement({
    required String siteId,
    required double latitude,
    required double longitude,
    required double precisionMetres,
    required int nbMesures,
    bool positionSimulee = false,
  }) async {
    final res = await _dio.put<Map<String, dynamic>>(
      '$_adminBase/sites/$siteId/emplacement',
      data: {
        'latitude': latitude,
        'longitude': longitude,
        'precision_metres': precisionMetres,
        'nb_mesures': nbMesures,
        'position_simulee': positionSimulee,
      },
    );
    return PresenceSite.fromJson(res.data ?? const {});
  }

  // --- Pointage manuel (D-P04) ---

  Future<DemandeManuelle> demanderPointageManuel({
    required String pointageRejeteId,
    required String justification,
  }) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '$_mobileBase/demandes-manuelles',
      data: {
        'pointage_rejete_id': pointageRejeteId,
        'justification': justification,
      },
    );
    return DemandeManuelle.fromJson(res.data ?? const {});
  }

  Future<List<DemandeManuelle>> mesDemandesManuelles() async {
    final res = await _dio.get<dynamic>('$_mobileBase/demandes-manuelles/moi');
    return _parseList(res.data, DemandeManuelle.fromJson);
  }

  Future<List<DemandeManuelle>> demandesManuellesAValider() async {
    final res = await _dio.get<dynamic>('$_mobileBase/demandes-manuelles/a-valider');
    return _parseList(res.data, DemandeManuelle.fromJson);
  }

  /// [commentaire] : obligatoire côté serveur si la demande porte un signal (D-P24.b), sinon facultatif.
  Future<DemandeManuelle> validerDemandeManuelle(String id, {String? commentaire}) async {
    final texte = commentaire?.trim();
    final res = await _dio.post<Map<String, dynamic>>(
      '$_mobileBase/demandes-manuelles/$id/valider',
      data: {if (texte != null && texte.isNotEmpty) 'commentaire': texte},
    );
    return DemandeManuelle.fromJson(res.data ?? const {});
  }

  Future<DemandeManuelle> refuserDemandeManuelle(String id, String motif) async {
    final res = await _dio.post<Map<String, dynamic>>(
      '$_mobileBase/demandes-manuelles/$id/refuser',
      data: {'motif': motif},
    );
    return DemandeManuelle.fromJson(res.data ?? const {});
  }

  List<T> _parseList<T>(
    dynamic data,
    T Function(Map<String, dynamic>) fromJson,
  ) {
    final items = <dynamic>[];
    if (data is List) {
      items.addAll(data);
    } else if (data is Map) {
      final content = data['content'] ?? data['items'] ?? data['data'];
      if (content is List) {
        items.addAll(content);
      }
    }
    return items
        .whereType<Map>()
        .map((e) => fromJson(Map<String, dynamic>.from(e)))
        .toList();
  }
}
