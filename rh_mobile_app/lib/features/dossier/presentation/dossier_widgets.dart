import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../../../core/format/formats.dart';
import '../../../core/theme/app_theme.dart';
import '../data/dossier_models.dart';

/// Carte blanche avec un titre de section.
class SectionDossier extends StatelessWidget {
  const SectionDossier({super.key, required this.titre, required this.children});

  final String titre;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: AppTheme.surface,
        borderRadius: BorderRadius.circular(16),
        border: Border.all(color: AppTheme.border, width: 0.5),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(titre, style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 15)),
          const SizedBox(height: 10),
          ...children,
        ],
      ),
    );
  }
}

/// Ligne « libellé : valeur ».
class LigneInfo extends StatelessWidget {
  const LigneInfo({super.key, required this.libelle, required this.valeur});

  final String libelle;
  final String? valeur;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 4),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SizedBox(
            width: 110,
            child: Text(libelle, style: const TextStyle(fontSize: 12, color: AppTheme.textSecondary)),
          ),
          Expanded(
            child: SelectableText(
              (valeur == null || valeur!.isEmpty) ? kValeurAbsente : valeur!,
              style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w600),
            ),
          ),
        ],
      ),
    );
  }
}

/// Personne cliquable : initiale, nom, fonction et unité.
class LignePersonne extends StatelessWidget {
  const LignePersonne({super.key, required this.nom, this.sousTitre, this.onTap});

  final String nom;
  final String? sousTitre;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    return ListTile(
      contentPadding: EdgeInsets.zero,
      dense: true,
      leading: CircleAvatar(
        radius: 18,
        backgroundColor: AppTheme.primarySurface,
        child: Text(
          initialeDe(nom),
          style: const TextStyle(color: AppTheme.primary, fontWeight: FontWeight.w700),
        ),
      ),
      title: Text(nom, style: const TextStyle(fontWeight: FontWeight.w600)),
      subtitle: (sousTitre == null || sousTitre!.isEmpty) ? null : Text(sousTitre!),
      trailing: onTap == null ? null : const Icon(Icons.chevron_right_rounded, size: 20),
      onTap: onTap,
    );
  }
}

/// Carte en lecture seule affichant le régime de travail actif (D-P29..D-P36).
/// Masquée silencieusement si non autorisée ou absente.
class SectionRegimeTravail extends StatelessWidget {
  const SectionRegimeTravail({
    super.key,
    required this.asyncRegime,
  });

  final AsyncValue<RegimeCollaborateur?> asyncRegime;

  @override
  Widget build(BuildContext context) {
    return asyncRegime.when(
      loading: () => const SizedBox.shrink(),
      error: (_, __) => const SizedBox.shrink(),
      data: (data) {
        final regime = data?.regimeActuel;
        if (data == null || regime == null) return const SizedBox.shrink();
        final libelle = data.estRegimeDefaut
            ? '${regime.libelle} (par défaut)'
            : regime.libelle;
        return Padding(
          padding: const EdgeInsets.only(bottom: 12),
          child: SectionDossier(
            titre: 'Régime de travail',
            children: [
              LigneInfo(libelle: 'Régime', valeur: libelle),
              LigneInfo(libelle: 'Volume', valeur: regime.volumeAffiche),
              if (regime.heuresJourReference != null)
                LigneInfo(
                  libelle: 'Jour de référence',
                  valeur: '${formatDecimal(regime.heuresJourReference!)} h / jour',
                ),
              if (regime.joursOuvres.isNotEmpty)
                LigneInfo(libelle: 'Jours ouvrés', valeur: regime.joursOuvresAffiche),
              LigneInfo(
                libelle: 'Heures sup.',
                valeur: regime.genereHeuresSup ? 'Éligible' : 'Non éligible',
              ),
            ],
          ),
        );
      },
    );
  }
}
