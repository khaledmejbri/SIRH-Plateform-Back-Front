// Politique effective de pointage (D-P44, ADR-moteur-regles-applicatives-BRMS).

import 'presence_models.dart';

/// Modes de calcul de la journée renvoyés par la politique BRMS `POINTAGE`.
abstract final class ModeCalculJournee {
  static const pairesStrictes = 'PAIRES_STRICTES';
  static const pointageUniquePresence = 'POINTAGE_UNIQUE_PRESENCE';
}

/// Projection mobile de la politique `POINTAGE` effective pour un collaborateur / site.
class PolitiquePointageMobile {
  static const List<String> typesStandard = [
    'ENTREE',
    'DEBUT_PAUSE',
    'FIN_PAUSE',
    'SORTIE',
  ];

  final bool pausesActivees;
  final String modeCalculJournee;
  final bool sortieRequise;
  final List<String> typesAutorises;
  final int pauseAutoDeduiteMinutes;

  const PolitiquePointageMobile({
    this.pausesActivees = true,
    this.modeCalculJournee = ModeCalculJournee.pairesStrictes,
    this.sortieRequise = true,
    this.typesAutorises = typesStandard,
    this.pauseAutoDeduiteMinutes = 0,
  });

  /// Politique par défaut (repli non bloquant si l'API est absente ou en erreur).
  static const PolitiquePointageMobile standard = PolitiquePointageMobile();

  /// Mode présence journalière : un seul pointage d'entrée suffit.
  bool get estPointageUnique =>
      modeCalculJournee == ModeCalculJournee.pointageUniquePresence || !sortieRequise;

  /// Vrai lorsqu'une pause automatique est déduite et que les pauses manuelles sont désactivées.
  bool get afficherNotePauseAuto => !pausesActivees && pauseAutoDeduiteMinutes > 0;

  /// Indique si un type de pointage donné est autorisé par la politique courante.
  bool typeAutorise(TypePointage type) {
    if (estPointageUnique) {
      return type == TypePointage.entree;
    }
    if (!pausesActivees &&
        (type == TypePointage.debutPause || type == TypePointage.finPause)) {
      return false;
    }
    if (typesAutorises.isEmpty) {
      return true;
    }
    return typesAutorises.contains(type.apiValue);
  }

  /// Liste ordonnée des boutons de type de pointage à afficher.
  List<TypePointage> get typesAffiches {
    if (estPointageUnique) {
      return const [TypePointage.entree];
    }
    final filtres = TypePointage.values.where(typeAutorise).toList(growable: false);
    if (filtres.isNotEmpty) {
      return filtres;
    }
    return const [TypePointage.entree];
  }

  /// Suggestion contextuelle adaptée à la politique effective (D-P39 + D-P44).
  TypePointage suggestionSelonPolitique(TypePointage? dernier) {
    if (estPointageUnique) {
      return TypePointage.entree;
    }
    if (!pausesActivees) {
      return switch (dernier) {
        TypePointage.entree ||
        TypePointage.debutPause ||
        TypePointage.finPause =>
          TypePointage.sortie,
        TypePointage.sortie || null => TypePointage.entree,
      };
    }
    final base = TypePointage.suggestionApres(dernier);
    if (typeAutorise(base)) {
      return base;
    }
    return typesAffiches.first;
  }

  factory PolitiquePointageMobile.fromJson(Map<String, dynamic> json) {
    final pauses = json['pauses_activees'];
    final modeBrut = json['mode_calcul_journee']?.toString().trim().toUpperCase();
    final sortie = json['sortie_requise'];
    final typesBruts = json['types_autorises'];
    final pauseAuto = _parseEntierPositif(json['pause_auto_deduite_minutes']);

    final types = typesBruts is List
        ? typesBruts
            .map((e) => e?.toString().trim().toUpperCase() ?? '')
            .where((e) => e.isNotEmpty)
            .toList(growable: false)
        : const <String>[];

    return PolitiquePointageMobile(
      pausesActivees: pauses is bool ? pauses : true,
      modeCalculJournee: (modeBrut == null || modeBrut.isEmpty)
          ? ModeCalculJournee.pairesStrictes
          : modeBrut,
      sortieRequise: sortie is bool ? sortie : true,
      typesAutorises: types.isEmpty ? typesStandard : types,
      pauseAutoDeduiteMinutes: pauseAuto,
    );
  }
}

int _parseEntierPositif(dynamic brut) {
  final val = brut is num ? brut.toInt() : int.tryParse('${brut ?? ''}') ?? 0;
  return val < 0 ? 0 : val;
}
