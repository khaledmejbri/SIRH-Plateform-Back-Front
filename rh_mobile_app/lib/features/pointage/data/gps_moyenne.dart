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

  /// Moyenne pondérée robuste (D-P42) :
  /// priorité GNSS, filtre cinématique multipath, clustering dès 3 fixes,
  /// pondération 1/max(σ, 3 m)² × légère récence et plancher d'incertitude par dispersion.
  static MoyenneGps? moyenne(List<GpsFix> mesures) {
    final aUnFauxGps = mesures.any((m) => m.isMock);
    final avecPrecision = mesures
        .where(
          (m) =>
              m.accuracyMeters != null &&
              m.accuracyMeters! > 0 &&
              m.accuracyMeters!.isFinite,
        )
        .toList();
    if (avecPrecision.isEmpty) return null;

    // 1. Priorité GNSS si au moins 2 fixes GNSS/GPS corrects (<= 20 m).
    final gnssFixes = avecPrecision
        .where(
          (m) =>
              (m.isGnss || m.provider == 'gps') &&
              m.accuracyMeters! <= 20.0,
        )
        .toList();
    final List<GpsFix> sourceFiltree;
    if (gnssFixes.length >= 2) {
      final meilleureGnss = gnssFixes
          .map((m) => m.accuracyMeters!)
          .reduce(math.min);
      sourceFiltree = avecPrecision
          .where(
            (m) =>
                (m.isGnss || m.provider == 'gps') && m.accuracyMeters! <= 20.0 ||
                (m.provider != 'network' &&
                    m.accuracyMeters! <= meilleureGnss * 1.5),
          )
          .toList();
    } else {
      sourceFiltree = avecPrecision;
    }

    final meilleure = sourceFiltree
        .map((m) => m.accuracyMeters!)
        .reduce(math.min);
    final parPrecision = sourceFiltree
        .where((m) => m.accuracyMeters! <= meilleure * facteurEcart)
        .toList();

    final sansPicsMultipath = _filtrerSautsCinematiques(parPrecision);
    final gardees = _filtrerValeursAberrantes(sansPicsMultipath, meilleure);

    var sommePoids = 0.0;
    var lat = 0.0;
    var lon = 0.0;
    var precision = 0.0;
    for (var idx = 0; idx < gardees.length; idx++) {
      final m = gardees[idx];
      final sigma = math.max(m.accuracyMeters!, 3.0);
      final poidsBase = 1.0 / (sigma * sigma);
      final facteurRecence = gardees.length > 1
          ? (1.0 + 0.35 * (idx / (gardees.length - 1)))
          : 1.0;
      final poids = poidsBase * facteurRecence;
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

    final precMoy = precision / sommePoids;
    final precisionFinale = (gardees.length >= 2 && dispersion > precMoy * 1.5)
        ? math.max(precMoy, dispersion * 0.5)
        : precMoy;

    return MoyenneGps(
      latitude: latMoy,
      longitude: lonMoy,
      precisionMetres: precisionFinale,
      nbMesures: gardees.length,
      positionSimulee: aUnFauxGps,
      dispersionMetres: dispersion,
    );
  }

  /// Écarte un pic multipath isolé (> 20 m/s aller ET > 20 m/s retour alors que les voisins sont <= 15 m).
  static List<GpsFix> _filtrerSautsCinematiques(List<GpsFix> mesures) {
    final horodatees = mesures.where((m) => m.timestampMs != null).toList();
    if (horodatees.length < 3) return mesures;

    final ordonnees = [...horodatees]
      ..sort((a, b) => a.timestampMs!.compareTo(b.timestampMs!));
    final aEcarter = <GpsFix>{};

    for (var i = 1; i < ordonnees.length - 1; i++) {
      final prev = ordonnees[i - 1];
      final curr = ordonnees[i];
      final next = ordonnees[i + 1];
      if (aEcarter.contains(prev)) continue;

      final dt1 = (curr.timestampMs! - prev.timestampMs!) / 1000.0;
      final dt2 = (next.timestampMs! - curr.timestampMs!) / 1000.0;
      if (dt1 <= 0 || dt2 <= 0) continue;

      final distAller = distanceMetres(prev.latitude, prev.longitude, curr.latitude, curr.longitude);
      final distRetour = distanceMetres(curr.latitude, curr.longitude, next.latitude, next.longitude);
      final distVoisins = distanceMetres(prev.latitude, prev.longitude, next.latitude, next.longitude);

      if (distAller / dt1 > 20.0 && distRetour / dt2 > 20.0 && distVoisins <= 15.0) {
        aEcarter.add(curr);
      }
    }

    if (aEcarter.isEmpty) return mesures;
    final filtrees = mesures.where((m) => !aEcarter.contains(m)).toList();
    return filtrees.length >= 2 ? filtrees : mesures;
  }

  /// Clustering spatial dès 3 mesures (saut isolé) et filtre médian dès 4 mesures.
  static List<GpsFix> _filtrerValeursAberrantes(List<GpsFix> mesures, double meilleure) {
    if (mesures.length < 3) return mesures;

    if (mesures.length == 3) {
      final d01 = distanceMetres(mesures[0].latitude, mesures[0].longitude, mesures[1].latitude, mesures[1].longitude);
      final d02 = distanceMetres(mesures[0].latitude, mesures[0].longitude, mesures[2].latitude, mesures[2].longitude);
      final d12 = distanceMetres(mesures[1].latitude, mesures[1].longitude, mesures[2].latitude, mesures[2].longitude);

      final double dMin;
      final int idxA;
      final int idxB;
      final double dAK;
      final double dBK;
      if (d01 <= d02 && d01 <= d12) {
        dMin = d01;
        idxA = 0;
        idxB = 1;
        dAK = d02;
        dBK = d12;
      } else if (d02 <= d01 && d02 <= d12) {
        dMin = d02;
        idxA = 0;
        idxB = 2;
        dAK = d01;
        dBK = d12;
      } else {
        dMin = d12;
        idxA = 1;
        idxB = 2;
        dAK = d01;
        dBK = d02;
      }

      final seuilPaire = math.max(12.0, meilleure * 1.5);
      final seuilOutlier = math.max(20.0, dMin * 2.5);
      if (dMin <= seuilPaire && dAK > seuilOutlier && dBK > seuilOutlier) {
        // Respecter l'ordre chronologique d'entrée (important pour le poids de récence).
        final indices = [idxA, idxB]..sort();
        return [mesures[indices[0]], mesures[indices[1]]];
      }
      return mesures;
    }

    final medLat = _mediane(mesures.map((m) => m.latitude).toList());
    final medLon = _mediane(mesures.map((m) => m.longitude).toList());
    final distances = mesures
        .map((m) => distanceMetres(medLat, medLon, m.latitude, m.longitude))
        .toList();
    final medDist = _mediane(distances);
    final seuil = math.max(12.0, medDist * 2.5);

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

/// Marge d'incertitude compensée (D-P42), formule strictement identique à `HaversineService.calculerMargeIncertitude`.
double calculerMargeIncertitudeTerrain({
  required double precisionMetres,
  double? precisionAncrageMetres,
  required int rayonMetres,
  bool interieur = false,
  bool borneEcran = false,
}) {
  if (!precisionMetres.isFinite || precisionMetres < 0) return 0.0;
  final ancrage = (precisionAncrageMetres != null &&
          precisionAncrageMetres.isFinite &&
          precisionAncrageMetres > 0)
      ? precisionAncrageMetres
      : (interieur ? 10.0 : 0.0);
  final sigmaComb = math.sqrt(precisionMetres * precisionMetres + ancrage * ancrage);
  if (interieur && borneEcran) {
    return math.min(sigmaComb, 50.0);
  }
  if (interieur) {
    return math.min(sigmaComb, 35.0);
  }
  return math.min(sigmaComb, math.min(math.max(0, rayonMetres) * 0.6, 15.0));
}

/// Distance effective après déduction de la marge d'incertitude compensée (D-P42).
double distanceEffectiveTerrain({
  required double distanceMetres,
  required double margeIncertitudeMetres,
}) =>
    math.max(0.0, distanceMetres - math.max(0.0, margeIncertitudeMetres));

/// Verdict affiché par l'écran de test terrain (D-P02), aligné sur les règles serveur D-P01 / D-P38 / D-P42.
enum VerdictTerrain { dansLaZone, horsZone, precisionInsuffisante, positionSimulee }

VerdictTerrain verdictTerrain({
  required double distanceMetres,
  required double? precisionMetres,
  required int rayonMetres,
  required bool positionSimulee,
  bool interieur = false,
  double? precisionAncrageMetres,
  bool borneEcran = false,
}) {
  if (positionSimulee) return VerdictTerrain.positionSimulee;
  if (interieur && borneEcran) {
    if (precisionMetres == null ||
        !precisionMetres.isFinite ||
        precisionMetres < 0 ||
        precisionMetres > 100) {
      return VerdictTerrain.dansLaZone;
    }
    final marge = calculerMargeIncertitudeTerrain(
      precisionMetres: precisionMetres,
      precisionAncrageMetres: precisionAncrageMetres,
      rayonMetres: rayonMetres,
      interieur: true,
      borneEcran: true,
    );
    final distEff = distanceEffectiveTerrain(
      distanceMetres: distanceMetres,
      margeIncertitudeMetres: marge,
    );
    return distEff <= math.max(rayonMetres.toDouble(), 100.0)
        ? VerdictTerrain.dansLaZone
        : VerdictTerrain.horsZone;
  }
  // D-P38 : en intérieur, précision tolérée jusqu'à 100 m ; en extérieur, précision <= rayon (plafonné à 100 m).
  final precisionMax = interieur ? 100 : math.min(rayonMetres, 100);
  if (precisionMetres == null || !precisionMetres.isFinite || precisionMetres > precisionMax) {
    return VerdictTerrain.precisionInsuffisante;
  }
  final marge = calculerMargeIncertitudeTerrain(
    precisionMetres: precisionMetres,
    precisionAncrageMetres: precisionAncrageMetres,
    rayonMetres: rayonMetres,
    interieur: interieur,
    borneEcran: borneEcran,
  );
  final distEff = distanceEffectiveTerrain(
    distanceMetres: distanceMetres,
    margeIncertitudeMetres: marge,
  );
  return distEff <= rayonMetres
      ? VerdictTerrain.dansLaZone
      : VerdictTerrain.horsZone;
}
