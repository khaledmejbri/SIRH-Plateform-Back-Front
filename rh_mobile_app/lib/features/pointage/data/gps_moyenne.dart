import 'dart:math' as math;

import 'presence_gps.dart';

/// Résultat de la pose d'un emplacement par moyenne de mesures (D-P03) ou d'une stabilisation au pointage.
class MoyenneGps {
  const MoyenneGps({
    required this.latitude,
    required this.longitude,
    required this.precisionMetres,
    required this.nbMesures,
    required this.positionSimulee,
    this.dispersionMetres = 0,
  });

  final double latitude;
  final double longitude;

  /// Précision retenue : moyenne des précisions des mesures gardées, pondérée comme la position.
  final double precisionMetres;
  final int nbMesures;

  /// Au moins une mesure venait d'une appli de faux GPS (contrôlé sur toutes les mesures brutes).
  final bool positionSimulee;

  /// Distance maximale (m) entre les mesures retenues et la position moyenne finale (indicateur de stabilité).
  final double dispersionMetres;
}

/// Calculs GPS côté mobile : moyenne pondérée robuste aux sauts multipaths et distance au site.
abstract final class GpsCalcul {
  /// Les mesures plus de 2 fois moins précises que la meilleure sont écartées.
  static const facteurEcart = 2.0;

  /// Moyenne pondérée par 1/précision² avec rejet des valeurs spatiales aberrantes (sauts indoor 30–50 m).
  static MoyenneGps? moyenne(List<GpsFix> mesures) {
    final avecPrecision = mesures
        .where((m) => m.accuracyMeters != null && m.accuracyMeters! > 0)
        .toList();
    if (avecPrecision.isEmpty) return null;

    final meilleure = avecPrecision
        .map((m) => m.accuracyMeters!)
        .reduce(math.min);
    final parPrecision = avecPrecision
        .where((m) => m.accuracyMeters! <= meilleure * facteurEcart)
        .toList();

    final gardees = _filtrerValeursAberrantes(parPrecision);

    var sommePoids = 0.0;
    var lat = 0.0;
    var lon = 0.0;
    var precision = 0.0;
    for (final m in gardees) {
      final poids = 1 / (m.accuracyMeters! * m.accuracyMeters!);
      sommePoids += poids;
      lat += m.latitude * poids;
      lon += m.longitude * poids;
      precision += m.accuracyMeters! * poids;
    }
    final latMoy = lat / sommePoids;
    final lonMoy = lon / sommePoids;
    var dispersion = 0.0;
    for (final m in gardees) {
      final d = distanceMetres(latMoy, lonMoy, m.latitude, m.longitude);
      if (d > dispersion) dispersion = d;
    }

    return MoyenneGps(
      latitude: latMoy,
      longitude: lonMoy,
      precisionMetres: precision / sommePoids,
      nbMesures: gardees.length,
      positionSimulee: mesures.any((m) => m.isMock),
      dispersionMetres: dispersion,
    );
  }

  /// Écarte les sauts spatiaux isolés (réflexion GPS / bascule antenne) dès qu'on dispose d'au moins 4 mesures.
  static List<GpsFix> _filtrerValeursAberrantes(List<GpsFix> mesures) {
    if (mesures.length < 4) return mesures;

    final medLat = _mediane(mesures.map((m) => m.latitude).toList());
    final medLon = _mediane(mesures.map((m) => m.longitude).toList());
    final distances = mesures
        .map((m) => distanceMetres(medLat, medLon, m.latitude, m.longitude))
        .toList();
    final medDist = _mediane(distances);
    final seuil = math.max(15.0, medDist * 2.5);

    final filtrees = <GpsFix>[];
    for (var i = 0; i < mesures.length; i++) {
      if (distances[i] <= seuil) {
        filtrees.add(mesures[i]);
      }
    }
    if (filtrees.length >= 2 && filtrees.length * 2 >= mesures.length) {
      return filtrees;
    }
    return mesures;
  }

  static double _mediane(List<double> valeurs) {
    final triees = [...valeurs]..sort();
    final milieu = triees.length ~/ 2;
    if (triees.length.isOdd) return triees[milieu];
    return (triees[milieu - 1] + triees[milieu]) / 2.0;
  }

  /// Distance Haversine en mètres (même formule que svc-presence).
  static double distanceMetres(
    double lat1,
    double lon1,
    double lat2,
    double lon2,
  ) {
    const rayonTerre = 6371000.0;
    double rad(double d) => d * math.pi / 180;
    final dLat = rad(lat2 - lat1);
    final dLon = rad(lon2 - lon1);
    final a = math.sin(dLat / 2) * math.sin(dLat / 2) +
        math.cos(rad(lat1)) *
            math.cos(rad(lat2)) *
            math.sin(dLon / 2) *
            math.sin(dLon / 2);
    return 2 * rayonTerre * math.asin(math.min(1, math.sqrt(a)));
  }
}

/// Verdict affiché par l'écran de test terrain (D-P02), aligné sur les règles serveur D-P01 / D-P38.
enum VerdictTerrain { dansLaZone, horsZone, precisionInsuffisante, positionSimulee }

VerdictTerrain verdictTerrain({
  required double distanceMetres,
  required double? precisionMetres,
  required int rayonMetres,
  required bool positionSimulee,
  bool interieur = false,
}) {
  if (positionSimulee) return VerdictTerrain.positionSimulee;
  // D-P38 : en intérieur, précision tolérée jusqu'à 100 m ; en extérieur, précision <= rayon (plafonné à 100 m).
  final precisionMax = interieur ? 100 : math.min(rayonMetres, 100);
  if (precisionMetres == null || precisionMetres > precisionMax) {
    return VerdictTerrain.precisionInsuffisante;
  }
  return distanceMetres <= rayonMetres
      ? VerdictTerrain.dansLaZone
      : VerdictTerrain.horsZone;
}
