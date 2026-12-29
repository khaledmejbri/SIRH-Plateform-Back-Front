import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:rh_mobile_app/features/facial/providers/facial_controller.dart';
import 'package:rh_mobile_app/features/pointage/data/politique_pointage_mobile.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_models.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_repository.dart';
import 'package:rh_mobile_app/features/pointage/presentation/pointage_screen.dart';

class _FauxPresenceRepo extends PresenceRepository {
  _FauxPresenceRepo() : super(Dio());

  @override
  Future<List<PointageHistoriqueItem>> mesPointages({
    int page = 0,
    int size = 20,
  }) async =>
      const [];

  @override
  Future<PolitiquePointageMobile> fetchPolitiqueEffective({String? siteId}) async =>
      PolitiquePointageMobile.standard;
}

class _FauxFacialController extends FacialController {
  _FauxFacialController(super.ref);

  @override
  Future<void> rafraichir() async {}
}

void main() {
  const channel = MethodChannel('rh_connect/location');

  tearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
  });

  Widget buildApp() {
    return ProviderScope(
      overrides: [
        presenceRepositoryProvider.overrideWithValue(_FauxPresenceRepo()),
        facialControllerProvider.overrideWith((ref) => _FauxFacialController(ref)),
      ],
      child: const MaterialApp(
        home: PointageScreen(),
      ),
    );
  }

  testWidgets(
      'affiche le bandeau localisation desactivee, ouvre les reglages et se masque a la reprise',
      (tester) async {
    tester.view.physicalSize = const Size(800, 1200);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(() {
      tester.view.resetPhysicalSize();
      tester.view.resetDevicePixelRatio();
    });

    var locationEnabled = false;
    var settingsOpened = 0;

    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      switch (call.method) {
        case 'isLocationEnabled':
          return locationEnabled;
        case 'openLocationSettings':
          settingsOpened++;
          return true;
        default:
          return null;
      }
    });

    await tester.pumpWidget(buildApp());
    await tester.pumpAndSettle();

    expect(find.byKey(const Key('banner_localisation_desactivee')), findsOneWidget);
    expect(find.byKey(const Key('btn_ouvrir_localisation')), findsOneWidget);

    await tester.tap(find.byKey(const Key('btn_ouvrir_localisation')));
    await tester.pumpAndSettle();
    expect(settingsOpened, 1);

    // Clic sur "Lancer le scanner" avec GPS coupe -> dialogue au lieu de la camera
    await tester.ensureVisible(find.text('Lancer le scanner'));
    await tester.tap(find.text('Lancer le scanner'));
    await tester.pumpAndSettle();
    expect(find.text('Localisation désactivée'), findsOneWidget);
    expect(find.byKey(const Key('btn_dialog_ouvrir_localisation')), findsOneWidget);

    await tester.tap(find.byKey(const Key('btn_dialog_ouvrir_localisation')));
    await tester.pumpAndSettle();
    expect(settingsOpened, 2);

    // L'utilisateur active la localisation et revient dans l'application
    locationEnabled = true;
    tester.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await tester.pumpAndSettle();

    expect(find.byKey(const Key('banner_localisation_desactivee')), findsNothing);
  });
}
