import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:rh_mobile_app/features/pointage/data/presence_gps.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_models.dart';

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  const channel = MethodChannel('rh_connect/location');
  final calls = <MethodCall>[];

  tearDown(() {
    calls.clear();
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(channel, null);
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
}
