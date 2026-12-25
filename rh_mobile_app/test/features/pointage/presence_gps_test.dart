import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:rh_mobile_app/features/pointage/data/gps_moyenne.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_gps.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_models.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('rh_connect/location');
  const streamChannel = MethodChannel('rh_connect/location_stream');
  const permChannel = MethodChannel('flutter.baseflow.com/permissions/methods');
  final calls = <MethodCall>[];

  void emitStreamEvent(Map<String, Object?> payload) {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .handlePlatformMessage(
      'rh_connect/location_stream',
      const StandardMethodCodec().encodeSuccessEnvelope(payload),
      (_) {},
    );
  }

  void mockLocationGranted() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(permChannel, (call) async {
      if (call.method == 'checkPermissionStatus') return 1; // granted
      if (call.method == 'requestPermissions') {
        final perms = (call.arguments as List?) ?? const [];
        return {for (final p in perms) p: 1};
      }
      return 1;
    });
  }

  tearDown(() {
    calls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(streamChannel, null);
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(permChannel, null);
  });

  test('etatService renvoie active quand isLocationEnabled retourne true', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      calls.add(call);
      if (call.method == 'isLocationEnabled') return true;
      return null;
    });

    final etat = await PresenceGps.etatService();
    expect(etat, EtatServiceLocalisation.active);
    expect(calls.map((c) => c.method), ['isLocationEnabled']);
  });

  test('etatService renvoie desactive quand isLocationEnabled retourne false', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'isLocationEnabled') return false;
      return null;
    });

    final etat = await PresenceGps.etatService();
    expect(etat, EtatServiceLocalisation.desactive);
  });

  test('etatService renvoie nonSupporte sans plugin natif', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);

    final etat = await PresenceGps.etatService();
    expect(etat, EtatServiceLocalisation.nonSupporte);
  });

  test('ouvrirReglagesLocalisation appelle openLocationSettings', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      calls.add(call);
      if (call.method == 'openLocationSettings') return true;
      return null;
    });

    final ok = await PresenceGps.ouvrirReglagesLocalisation();
    expect(ok, isTrue);
    expect(calls.map((c) => c.method), ['openLocationSettings']);
  });

  test('obtain signale locationDisabled quand la localisation est coupee', () async {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'isLocationEnabled') return false;
      return null;
    });

    final res = await PresenceGps.obtain();
    expect(res.position, isNull);
    expect(res.locationDisabled, isTrue);
    expect(res.error, contains('désactivée'));
  });

  test('PointageRequest reconnait un QR dynamique et omet lat/lon si null (D-P38)', () {
    expect(PointageRequest.estQrDynamique('d1.site.1.123.sig'), isTrue);
    expect(PointageRequest.estQrDynamique('p1.site.1.sig'), isFalse);

    const req = PointageRequest(
      qrToken: 'd1.site.1.123.sig',
      type: TypePointage.entree,
      idempotencyKey: 'idem-1',
    );
    final json = req.toJson();
    expect(json.containsKey('latitude'), isFalse);
    expect(json.containsKey('longitude'), isFalse);
    expect(json['qr_token'], 'd1.site.1.123.sig');
  });

  test('GpsFix.estDoublonDe distingue un cache rejoué d’un nouveau fix', () {
    const a = GpsFix(latitude: 36.8065, longitude: 10.1815, accuracyMeters: 12, timestampMs: 1000);
    const memeCache = GpsFix(latitude: 36.8065, longitude: 10.1815, accuracyMeters: 12, timestampMs: 1000);
    const fixSuivant = GpsFix(latitude: 36.8065, longitude: 10.1815, accuracyMeters: 12, timestampMs: 2000);
    const mock = GpsFix(latitude: 36.8065, longitude: 10.1815, accuracyMeters: 12, timestampMs: 1000, isMock: true);

    expect(memeCache.estDoublonDe(a), isTrue);
    expect(fixSuivant.estDoublonDe(a), isFalse);
    expect(mock.estDoublonDe(a), isFalse);
  });

  test('PointageResult lit accuracy_metres renvoyé par le serveur', () {
    final res = PointageResult.fromJson(const {
      'id': 'p-1',
      'statut': 'REJETE_HORS_ZONE',
      'distance_metres': 38.4,
      'accuracy_metres': 22.0,
    });
    expect(res.distanceMetres, 38.4);
    expect(res.accuracyMetres, 22.0);
  });

  test('echantillonner utilise le flux continu et ignore les doublons en cache', () async {
    mockLocationGranted();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'isLocationEnabled') return true;
      if (call.method == 'supportsLocationStream') return true;
      return null;
    });
    var streamListenCount = 0;
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(streamChannel, (call) async {
      if (call.method == 'listen') {
        streamListenCount++;
        Future<void>.microtask(() {
          emitStreamEvent({
            'latitude': 36.80650,
            'longitude': 10.18150,
            'accuracyMeters': 10.0,
            'isMock': false,
            'timestampMs': 1000,
            'provider': 'fused',
          });
          // Doublon exact (même timestampMs) -> ignoré
          emitStreamEvent({
            'latitude': 36.80650,
            'longitude': 10.18150,
            'accuracyMeters': 10.0,
            'isMock': false,
            'timestampMs': 1000,
            'provider': 'fused',
          });
          emitStreamEvent({
            'latitude': 36.80651,
            'longitude': 10.18151,
            'accuracyMeters': 8.0,
            'isMock': false,
            'timestampMs': 2000,
            'provider': 'fused',
          });
        });
      }
      return null;
    });

    final res = await PresenceGps.echantillonner(
      duree: const Duration(milliseconds: 120),
      maxMesures: 5,
      intervalleMin: Duration.zero,
    );

    expect(streamListenCount, 1);
    expect(res.error, isNull);
    expect(res.mesures, hasLength(2));
    expect(res.mesures.last.accuracyMeters, 8.0);
  });

  test('capturerPositionStabilisee converge rapidement avec préchauffage et rejette l’éloignement (> 15 m)', () async {
    mockLocationGranted();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'isLocationEnabled') return true;
      if (call.method == 'supportsLocationStream') return true;
      return null;
    });
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(streamChannel, (call) async => null);

    // 1) Préchauffage au point A (devant le site)
    final pre = PrechauffageGps();
    await pre.demarrer();
    emitStreamEvent({
      'latitude': 36.80650,
      'longitude': 10.18150,
      'accuracyMeters': 8.0,
      'isMock': false,
      'timestampMs': 1000,
      'provider': 'fused',
    });
    await Future<void>.delayed(const Duration(milliseconds: 10));
    expect(pre.mesuresRecentes(), hasLength(1));

    // 2) L'utilisateur s'est éloigné de 60 m avant de cliquer « Pointer » -> garde anti-éloignement !
    const lat60m = 36.80650 + (60.0 / 111320.0);
    final future = PresenceGps.capturerPositionStabilisee(
      prechauffage: pre,
      fenetreStabilisation: const Duration(milliseconds: 80),
      timeout: const Duration(milliseconds: 300),
    );
    await Future<void>.delayed(const Duration(milliseconds: 10));
    emitStreamEvent({
      'latitude': lat60m,
      'longitude': 10.18150,
      'accuracyMeters': 9.0,
      'isMock': false,
      'timestampMs': 2000,
      'provider': 'fused',
    });

    final res = await future;
    expect(res.error, isNull);
    expect(res.position, isNotNull);
    // La position renvoyée doit correspondre à la position réelle (60 m), pas au préchauffage (0 m)
    final distAuSite = GpsCalcul.distanceMetres(
      36.80650,
      10.18150,
      res.position!.latitude,
      res.position!.longitude,
    );
    expect(distAuSite, closeTo(60.0, 1.0));
    expect(pre.actif, isFalse);
  });

  test('capturerPositionStabilisee propage immédiatement un faux GPS (isMock)', () async {
    mockLocationGranted();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'isLocationEnabled') return true;
      if (call.method == 'supportsLocationStream') return true;
      return null;
    });
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(streamChannel, (call) async {
      if (call.method == 'listen') {
        Future<void>.microtask(() {
          emitStreamEvent({
            'latitude': 36.80650,
            'longitude': 10.18150,
            'accuracyMeters': 5.0,
            'isMock': true,
            'timestampMs': 3000,
            'provider': 'gps',
          });
        });
      }
      return null;
    });

    final res = await PresenceGps.capturerPositionStabilisee(
      fenetreStabilisation: const Duration(milliseconds: 200),
      timeout: const Duration(milliseconds: 500),
    );
    expect(res.position, isNotNull);
    expect(res.position!.isMock, isTrue);
  });

  test('capturerPositionStabilisee bascule sur obtain si location_stream est absent', () async {
    mockLocationGranted();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'isLocationEnabled') return true;
      if (call.method == 'getCurrentPosition') {
        return {
          'latitude': 36.80650,
          'longitude': 10.18150,
          'accuracyMeters': 7.5,
          'isMock': false,
        };
      }
      return null;
    });
    // streamChannel non mocké -> MissingPluginException -> repli sur obtain()

    final res = await PresenceGps.capturerPositionStabilisee(
      fenetreStabilisation: const Duration(milliseconds: 100),
      timeout: const Duration(milliseconds: 300),
    );
    expect(res.error, isNull);
    expect(res.position, isNotNull);
    expect(res.position!.accuracyMeters, 7.5);
  });

  test('capturerPositionStabilisee converge avant fin de fenêtre si préchauffage et post-clic cohérents <= 10 m', () async {
    mockLocationGranted();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'isLocationEnabled') return true;
      if (call.method == 'supportsLocationStream') return true;
      return null;
    });
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(streamChannel, (call) async => null);

    final pre = PrechauffageGps();
    await pre.demarrer();
    emitStreamEvent({
      'latitude': 36.80650,
      'longitude': 10.18150,
      'accuracyMeters': 7.0,
      'isMock': false,
      'timestampMs': 1000,
      'provider': 'fused',
    });
    await Future<void>.delayed(const Duration(milliseconds: 10));

    final sw = Stopwatch()..start();
    final future = PresenceGps.capturerPositionStabilisee(
      prechauffage: pre,
      fenetreStabilisation: const Duration(seconds: 3),
      timeout: const Duration(seconds: 5),
    );
    await Future<void>.delayed(const Duration(milliseconds: 10));
    emitStreamEvent({
      'latitude': 36.80652,
      'longitude': 10.18151,
      'accuracyMeters': 6.0,
      'isMock': false,
      'timestampMs': 2000,
      'provider': 'fused',
    });

    final res = await future;
    sw.stop();
    expect(res.error, isNull);
    expect(res.position, isNotNull);
    expect(sw.elapsedMilliseconds, lessThan(1500));
    expect(GpsCalcul.distanceMetres(36.80651, 10.181505, res.position!.latitude, res.position!.longitude), lessThan(3.0));
  });

  test('capturerPositionStabilisee prolonge en phase 2 et appelle onStatut si précision > cible', () async {
    mockLocationGranted();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'isLocationEnabled') return true;
      if (call.method == 'supportsLocationStream') return true;
      return null;
    });
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(streamChannel, (call) async => null);

    final statuts = <String>[];
    final future = PresenceGps.capturerPositionStabilisee(
      fenetreStabilisation: const Duration(milliseconds: 60),
      fenetreAffinement: const Duration(milliseconds: 220),
      timeout: const Duration(milliseconds: 500),
      precisionCibleMetres: 15.0,
      onStatut: statuts.add,
    );

    await Future<void>.delayed(const Duration(milliseconds: 10));
    // Fix imprécis (30 m > 15 m) : déclenche la phase 2 à 60 ms.
    emitStreamEvent({
      'latitude': 36.80650,
      'longitude': 10.18150,
      'accuracyMeters': 30.0,
      'isMock': false,
      'timestampMs': 1000,
      'provider': 'fused',
    });

    await Future<void>.delayed(const Duration(milliseconds: 80));
    // Fix précis en phase 2 -> termine avec la meilleure précision.
    emitStreamEvent({
      'latitude': 36.80651,
      'longitude': 10.18150,
      'accuracyMeters': 8.0,
      'isMock': false,
      'timestampMs': 2000,
      'provider': 'gps',
      'isGnss': true,
    });

    final res = await future;
    expect(statuts, contains('Affinement du signal GPS…'));
    expect(res.position, isNotNull);
    expect(res.position!.isGnss, isTrue);
    expect(res.position!.accuracyMeters, lessThan(12.0));
  });

  test('echantillonner ignore le warm-up quand >= 3 mesures suivent et préserve isMock', () async {
    mockLocationGranted();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, (call) async {
      if (call.method == 'isLocationEnabled') return true;
      if (call.method == 'supportsLocationStream') return true;
      return null;
    });
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(streamChannel, (call) async => null);

    final future = PresenceGps.echantillonner(
      duree: const Duration(milliseconds: 220),
      warmup: const Duration(milliseconds: 60),
      intervalleMin: Duration.zero,
      maxMesures: 5,
    );

    await Future<void>.delayed(const Duration(milliseconds: 10));
    // Warm-up : un fix normal (doit être écarté) et un fix mock (doit être préservé !).
    emitStreamEvent({
      'latitude': 36.80690,
      'longitude': 10.18190,
      'accuracyMeters': 40.0,
      'isMock': false,
      'timestampMs': 100,
      'provider': 'network',
    });
    emitStreamEvent({
      'latitude': 36.80691,
      'longitude': 10.18191,
      'accuracyMeters': 10.0,
      'isMock': true,
      'timestampMs': 150,
      'provider': 'gps',
    });

    await Future<void>.delayed(const Duration(milliseconds: 80));
    for (var i = 0; i < 3; i++) {
      emitStreamEvent({
        'latitude': 36.80650 + i * 0.00001,
        'longitude': 10.18150,
        'accuracyMeters': 7.0,
        'isMock': false,
        'timestampMs': 1000 + i * 1000,
        'provider': 'gps',
        'isGnss': true,
      });
    }

    final res = await future;
    expect(res.error, isNull);
    expect(res.mesures.any((m) => m.isMock), isTrue);
    expect(res.mesures.any((m) => m.provider == 'network'), isFalse);
    expect(res.mesures.where((m) => !m.isMock), hasLength(3));
  });
}
