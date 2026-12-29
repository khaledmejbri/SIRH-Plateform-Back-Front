import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:rh_mobile_app/features/facial/providers/facial_controller.dart';
import 'package:rh_mobile_app/features/pointage/data/fenetre_du_jour.dart';
import 'package:rh_mobile_app/features/pointage/data/politique_pointage_mobile.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_gps.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_models.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_repository.dart';
import 'package:rh_mobile_app/features/pointage/presentation/pointage_screen.dart';

class _FauxPresenceRepo extends PresenceRepository {
  _FauxPresenceRepo({
    required this.politiqueInitiale,
    this.politiqueRechargee,
    this.erreurPointage,
  }) : super(Dio());

  final PolitiquePointageMobile politiqueInitiale;
  final PolitiquePointageMobile? politiqueRechargee;
  final Object? erreurPointage;

  final List<String?> appelsPolitiqueSiteId = [];
  int nbAppelsCreerPointage = 0;

  @override
  Future<PolitiquePointageMobile> fetchPolitiqueEffective({String? siteId}) async {
    appelsPolitiqueSiteId.add(siteId);
    if (appelsPolitiqueSiteId.length > 1 && politiqueRechargee != null) {
      return politiqueRechargee!;
    }
    return politiqueInitiale;
  }

  @override
  Future<FenetreDuJour> fenetreDuJour(String qrToken) async {
    return FenetreDuJour(
      siteId: 'site-1',
      avecHoraire: false,
      politiquePointage: politiqueInitiale,
    );
  }

  @override
  Future<List<PointageHistoriqueItem>> mesPointages({
    int page = 0,
    int size = 20,
  }) async =>
      const [];

  @override
  Future<PointageResult> creerPointage(PointageRequest request) async {
    nbAppelsCreerPointage++;
    final erreur = erreurPointage;
    if (erreur != null) throw erreur;
    return const PointageResult(statut: PointageStatut.valide);
  }
}

class _FauxFacialController extends FacialController {
  _FauxFacialController(super.ref);

  @override
  Future<void> rafraichir() async {}

  @override
  Future<void> vider() async {}

  @override
  Future<String?> deviceIdPourPointage() async => 'device-test';
}

void main() {
  Widget construireApp(_FauxPresenceRepo repo) {
    return ProviderScope(
      overrides: [
        presenceRepositoryProvider.overrideWithValue(repo),
        facialControllerProvider.overrideWith((ref) => _FauxFacialController(ref)),
      ],
      child: MaterialApp(
        home: PointageScreen(
          scanQrOverride: (_) async => 'd1.qr.test',
          capturerGpsOverride: () async => (
            position: const GpsFix(
              latitude: 36.8,
              longitude: 10.1,
              accuracyMeters: 5,
            ),
            error: null,
            locationDisabled: false,
          ),
        ),
      ),
    );
  }

  void configurerEcranMobile(WidgetTester tester) {
    tester.view.physicalSize = const Size(360, 560);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(() {
      tester.view.resetPhysicalSize();
      tester.view.resetDevicePixelRatio();
    });
  }

  Future<void> ouvrirEtapeType(WidgetTester tester) async {
    await tester.pumpAndSettle();
    await tester.ensureVisible(find.text('Lancer le scanner'));
    await tester.tap(find.text('Lancer le scanner'));
    await tester.pumpAndSettle();
  }

  testWidgets('masque Début pause et Fin pause quand pausesActivees est faux',
      (tester) async {
    configurerEcranMobile(tester);
    final repo = _FauxPresenceRepo(
      politiqueInitiale: const PolitiquePointageMobile(
        pausesActivees: false,
        typesAutorises: ['ENTREE', 'SORTIE'],
      ),
    );

    await tester.pumpWidget(construireApp(repo));
    await ouvrirEtapeType(tester);

    expect(find.byKey(const Key('btn_type_entree')), findsOneWidget);
    expect(find.byKey(const Key('btn_type_sortie')), findsOneWidget);
    expect(find.byKey(const Key('btn_type_debut_pause')), findsNothing);
    expect(find.byKey(const Key('btn_type_fin_pause')), findsNothing);
    expect(find.byKey(const Key('note_pause_auto')), findsNothing);
  });

  testWidgets(
      'affiche banner_presence_journaliere et bouton unique en mode POINTAGE_UNIQUE_PRESENCE',
      (tester) async {
    configurerEcranMobile(tester);
    final repo = _FauxPresenceRepo(
      politiqueInitiale: const PolitiquePointageMobile(
        modeCalculJournee: ModeCalculJournee.pointageUniquePresence,
        sortieRequise: false,
        typesAutorises: ['ENTREE'],
      ),
    );

    await tester.pumpWidget(construireApp(repo));
    await ouvrirEtapeType(tester);

    expect(find.byKey(const Key('banner_presence_journaliere')), findsOneWidget);
    expect(
      find.text(
        'Mode présence journalière : un seul pointage d’entrée suffit aujourd’hui.',
      ),
      findsOneWidget,
    );
    expect(find.byKey(const Key('btn_type_entree')), findsOneWidget);
    expect(find.text('Entrée (Présence journalière)'), findsOneWidget);
    expect(find.byKey(const Key('btn_type_debut_pause')), findsNothing);
    expect(find.byKey(const Key('btn_type_fin_pause')), findsNothing);
    expect(find.byKey(const Key('btn_type_sortie')), findsNothing);

    final boutonSoumettre = tester.widget<FilledButton>(
      find.ancestor(
        of: find.text('Pointer avec ma position'),
        matching: find.bySubtype<FilledButton>(),
      ),
    );
    expect(boutonSoumettre.onPressed, isNotNull);
  });

  testWidgets('affiche note_pause_auto si pauses désactivées et pause auto > 0',
      (tester) async {
    configurerEcranMobile(tester);
    final repo = _FauxPresenceRepo(
      politiqueInitiale: const PolitiquePointageMobile(
        pausesActivees: false,
        typesAutorises: ['ENTREE', 'SORTIE'],
        pauseAutoDeduiteMinutes: 45,
      ),
    );

    await tester.pumpWidget(construireApp(repo));
    await ouvrirEtapeType(tester);

    expect(find.byKey(const Key('note_pause_auto')), findsOneWidget);
    expect(
      find.text(
        'Une pause automatique de 45 min est déduite sur votre journée.',
      ),
      findsOneWidget,
    );
  });

  testWidgets(
      'réinitialise la sélection et recharge la politique après 422 PAUSE_DESACTIVEE',
      (tester) async {
    configurerEcranMobile(tester);
    final erreurPause = DioException(
      requestOptions: RequestOptions(path: '/api/rh/v1/mobile/presence/pointages'),
      response: Response(
        requestOptions: RequestOptions(path: '/api/rh/v1/mobile/presence/pointages'),
        statusCode: 422,
        data: {'code': 'PAUSE_DESACTIVEE'},
      ),
      type: DioExceptionType.badResponse,
    );
    final repo = _FauxPresenceRepo(
      politiqueInitiale: PolitiquePointageMobile.standard,
      politiqueRechargee: const PolitiquePointageMobile(
        pausesActivees: false,
        typesAutorises: ['ENTREE', 'SORTIE'],
      ),
      erreurPointage: erreurPause,
    );

    await tester.pumpWidget(construireApp(repo));
    await ouvrirEtapeType(tester);

    expect(find.byKey(const Key('btn_type_debut_pause')), findsOneWidget);
    await tester.ensureVisible(find.byKey(const Key('btn_type_debut_pause')));
    await tester.tap(find.byKey(const Key('btn_type_debut_pause')));
    await tester.pumpAndSettle();

    await tester.ensureVisible(find.text('Pointer avec ma position'));
    await tester.tap(find.text('Pointer avec ma position'));
    await tester.pumpAndSettle();

    expect(repo.nbAppelsCreerPointage, 1);
    expect(repo.appelsPolitiqueSiteId, [null, 'site-1']);
    expect(
      find.text(
        'Le pointage des pauses n’est pas activé pour votre profil ou ce site.',
      ),
      findsOneWidget,
    );
    expect(find.byKey(const Key('btn_type_debut_pause')), findsNothing);
    expect(find.byKey(const Key('btn_type_fin_pause')), findsNothing);

    final boutonSoumettre = tester.widget<FilledButton>(
      find.ancestor(
        of: find.text('Pointer avec ma position'),
        matching: find.bySubtype<FilledButton>(),
      ),
    );
    expect(boutonSoumettre.onPressed, isNull);
  });
}
