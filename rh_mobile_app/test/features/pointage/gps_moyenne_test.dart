import 'package:flutter_test/flutter_test.dart';
import 'package:rh_mobile_app/features/pointage/data/gps_moyenne.dart';
import 'package:rh_mobile_app/features/pointage/data/presence_gps.dart';

void main() {
  group('GpsCalcul.moyenne (D-P03)', () {
    test('aucune mesure avec précision → null', () {
      expect(GpsCalcul.moyenne(const [GpsFix(latitude: 1, longitude: 1)]), isNull);
    });

    test('écarte les mesures 2× moins précises que la meilleure', () {
      final m = GpsCalcul.moyenne(const [
        GpsFix(latitude: 36.0, longitude: 10.0, accuracyMeters: 4),
        GpsFix(latitude: 36.0, longitude: 10.0, accuracyMeters: 6),
        GpsFix(latitude: 37.0, longitude: 11.0, accuracyMeters: 40),
      ])!;
      expect(m.nbMesures, 2);
      expect(m.latitude, closeTo(36.0, 1e-9));
      expect(m.precisionMetres, inInclusiveRange(4, 6));
    });

    test('pondère vers la mesure la plus précise', () {
      final m = GpsCalcul.moyenne(const [
        GpsFix(latitude: 36.0000, longitude: 10.0, accuracyMeters: 3),
        GpsFix(latitude: 36.0001, longitude: 10.0, accuracyMeters: 6),
      ])!;
      expect(m.latitude, lessThan(36.00005));
    });

    test('signale une position simulée', () {
      final m = GpsCalcul.moyenne(const [
        GpsFix(latitude: 36, longitude: 10, accuracyMeters: 3, isMock: true),
      ])!;
      expect(m.positionSimulee, isTrue);
    });

    test('écarte un saut multipath isolé de 45 m même si sa précision déclarée est correcte', () {
      // 5 mesures stables dans la pièce (~1 m d'écart) + 1 saut indoor à 45 m
      const saut45m = 36.8065 + (45.0 / 111320.0);
      final m = GpsCalcul.moyenne(const [
        GpsFix(latitude: 36.80650, longitude: 10.18150, accuracyMeters: 12),
        GpsFix(latitude: 36.80651, longitude: 10.18150, accuracyMeters: 11),
        GpsFix(latitude: 36.80649, longitude: 10.18151, accuracyMeters: 13),
        GpsFix(latitude: 36.80650, longitude: 10.18149, accuracyMeters: 12),
        GpsFix(latitude: 36.80651, longitude: 10.18151, accuracyMeters: 10),
        GpsFix(latitude: saut45m, longitude: 10.18150, accuracyMeters: 15),
      ])!;
      expect(m.nbMesures, 5);
      final erreur = GpsCalcul.distanceMetres(36.80650, 10.18150, m.latitude, m.longitude);
      expect(erreur, lessThan(3.0));
      expect(m.dispersionMetres, lessThan(3.0));
    });

    test('conserve le marqueur positionSimulee même si la mesure simulée est écartée comme aberrante', () {
      const saut60m = 36.8065 + (60.0 / 111320.0);
      final m = GpsCalcul.moyenne(const [
        GpsFix(latitude: 36.80650, longitude: 10.18150, accuracyMeters: 10),
        GpsFix(latitude: 36.80651, longitude: 10.18150, accuracyMeters: 10),
        GpsFix(latitude: 36.80649, longitude: 10.18151, accuracyMeters: 10),
        GpsFix(latitude: 36.80650, longitude: 10.18149, accuracyMeters: 10),
        GpsFix(latitude: saut60m, longitude: 10.18150, accuracyMeters: 12, isMock: true),
      ])!;
      expect(m.positionSimulee, isTrue);
    });
  });

  test('distance Haversine ≈ 25 m pour 25/111320 degré de latitude', () {
    final d = GpsCalcul.distanceMetres(36.8065, 10.1815, 36.8065 + 25 / 111320, 10.1815);
    expect(d, closeTo(25, 0.5));
  });

  group('verdictTerrain (règles D-P01)', () {
    test('dans la zone', () {
      expect(
        verdictTerrain(distanceMetres: 12, precisionMetres: 5, rayonMetres: 20, positionSimulee: false),
        VerdictTerrain.dansLaZone,
      );
    });
    test('précision > rayon', () {
      expect(
        verdictTerrain(distanceMetres: 5, precisionMetres: 30, rayonMetres: 20, positionSimulee: false),
        VerdictTerrain.precisionInsuffisante,
      );
    });
    test('hors zone', () {
      expect(
        verdictTerrain(distanceMetres: 25, precisionMetres: 5, rayonMetres: 20, positionSimulee: false),
        VerdictTerrain.horsZone,
      );
    });
    test('position simulée prioritaire', () {
      expect(
        verdictTerrain(distanceMetres: 1, precisionMetres: 2, rayonMetres: 20, positionSimulee: true),
        VerdictTerrain.positionSimulee,
      );
    });
    test('site intérieur D-P38 tolère une précision Wi-Fi/Fused jusqu’à 100 m', () {
      expect(
        verdictTerrain(
          distanceMetres: 15,
          precisionMetres: 60,
          rayonMetres: 30,
          positionSimulee: false,
          interieur: true,
        ),
        VerdictTerrain.dansLaZone,
      );
      expect(
        verdictTerrain(
          distanceMetres: 15,
          precisionMetres: 110,
          rayonMetres: 30,
          positionSimulee: false,
          interieur: true,
        ),
        VerdictTerrain.precisionInsuffisante,
      );
    });
  });
}
