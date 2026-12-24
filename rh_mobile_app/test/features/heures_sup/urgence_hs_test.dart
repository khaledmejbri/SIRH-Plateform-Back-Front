import 'dart:convert';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:rh_mobile_app/features/heures_sup/data/heures_sup_models.dart';
import 'package:rh_mobile_app/features/heures_sup/data/heures_sup_repository.dart';
import 'package:rh_mobile_app/features/heures_sup/data/heures_sup_validation.dart';

class _StubAdapter implements HttpClientAdapter {
  _StubAdapter(this._onFetch);
  final Future<ResponseBody> Function(RequestOptions options) _onFetch;

  @override
  void close({bool force = false}) {}

  @override
  Future<ResponseBody> fetch(
    RequestOptions options,
    Stream<List<int>>? requestStream,
    Future<void>? cancelFuture,
  ) =>
      _onFetch(options);
}

void main() {
  group('OuvertureUrgenceHs (D-P40)', () {
    test('toJson sérialise les champs attendus par le backend en UTC', () {
      final debut = DateTime.utc(2026, 12, 24, 19, 0);
      final fin = DateTime.utc(2026, 12, 25, 1, 0);
      final json = OuvertureUrgenceHsRequest(
        siteId: 'site-1',
        collaborateurIds: const ['col-1', 'col-2'],
        plageDebut: debut,
        plageFin: fin,
        motif: '  Panne serveur critique en production  ',
      ).toJson();

      expect(json['site_id'], 'site-1');
      expect(json['collaborateur_ids'], ['col-1', 'col-2']);
      expect(json['plage_debut_ts'], '2026-12-24T19:00:00.000Z');
      expect(json['plage_fin_ts'], '2026-12-25T01:00:00.000Z');
      expect(json['motif'], 'Panne serveur critique en production');
    });

    test('validerUrgenceHs contrôle site, collaborateurs, plage et motif >= 10 car.', () {
      final debut = DateTime(2026, 12, 24, 20, 0);
      final fin = DateTime(2026, 12, 24, 23, 0);

      expect(
        validerUrgenceHs(
          siteId: null,
          nbBeneficiaires: 1,
          plageDebut: debut,
          plageFin: fin,
          motif: 'Intervention urgente client',
        ),
        isNotNull,
      );
      expect(
        validerUrgenceHs(
          siteId: 's1',
          nbBeneficiaires: 0,
          plageDebut: debut,
          plageFin: fin,
          motif: 'Intervention urgente client',
        ),
        isNotNull,
      );
      expect(
        validerUrgenceHs(
          siteId: 's1',
          nbBeneficiaires: 2,
          plageDebut: fin,
          plageFin: debut,
          motif: 'Intervention urgente client',
        ),
        isNotNull,
      );
      expect(
        validerUrgenceHs(
          siteId: 's1',
          nbBeneficiaires: 2,
          plageDebut: debut,
          plageFin: fin,
          motif: 'Court',
        ),
        contains('10'),
      );
      expect(
        validerUrgenceHs(
          siteId: 's1',
          nbBeneficiaires: 2,
          plageDebut: debut,
          plageFin: fin,
          motif: 'Intervention urgente client',
        ),
        isNull,
      );
    });

    test('HeuresSupRepository.ouvrirUrgenceHs appelle POST /heures-sup/urgences', () async {
      RequestOptions? captured;
      final dio = Dio(BaseOptions(baseUrl: 'https://example.test'));
      dio.httpClientAdapter = _StubAdapter((options) async {
        captured = options;
        return ResponseBody.fromString(
          jsonEncode({
            'id': 'hs-1',
            'numero': 'HS-202612-0042',
            'statut': 'VALIDEE',
            'motif': 'Maintenance réseau urgente',
          }),
          200,
          headers: {
            Headers.contentTypeHeader: [Headers.jsonContentType],
          },
        );
      });

      final repo = HeuresSupRepository(dio);
      final res = await repo.ouvrirUrgenceHs(
        OuvertureUrgenceHsRequest(
          siteId: 'site-42',
          collaborateurIds: const ['c1', 'c2'],
          plageDebut: DateTime.utc(2026, 12, 24, 20, 0),
          plageFin: DateTime.utc(2026, 12, 25, 2, 0),
          motif: 'Maintenance réseau urgente',
        ),
      );

      expect(captured, isNotNull);
      expect(captured!.method, 'POST');
      expect(captured!.path, endsWith('/heures-sup/urgences'));
      final body = captured!.data as Map<String, dynamic>;
      expect(body['site_id'], 'site-42');
      expect(body['collaborateur_ids'], ['c1', 'c2']);
      expect(body['motif'], 'Maintenance réseau urgente');
      expect(res.id, 'hs-1');
      expect(res.numeroAffiche, 'HS-202612-0042');
      expect(res.validee, isTrue);
    });
  });
}
