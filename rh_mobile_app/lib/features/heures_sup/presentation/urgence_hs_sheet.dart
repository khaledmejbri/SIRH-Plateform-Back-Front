import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

import '../../../core/theme/app_theme.dart';
import '../../pointage/data/presence_errors.dart';
import '../data/heures_sup_models.dart';
import '../data/heures_sup_repository.dart';
import '../data/heures_sup_validation.dart';
import '../providers/heures_sup_providers.dart';
import 'heures_sup_widgets.dart';

/// Feuille modale « Urgence HS » (D-P40) permettant au RO / chef de département
/// d'ouvrir une plage d'heures supplémentaires d'urgence pour son équipe.
Future<bool?> ouvrirFeuilleUrgenceHs(BuildContext context) {
  return showModalBottomSheet<bool>(
    context: context,
    isScrollControlled: true,
    backgroundColor: AppTheme.surface,
    shape: const RoundedRectangleBorder(
      borderRadius: BorderRadius.vertical(top: Radius.circular(20)),
    ),
    builder: (_) => const UrgenceHsSheet(),
  );
}

class UrgenceHsSheet extends ConsumerStatefulWidget {
  const UrgenceHsSheet({super.key});

  @override
  ConsumerState<UrgenceHsSheet> createState() => _UrgenceHsSheetState();
}

class _UrgenceHsSheetState extends ConsumerState<UrgenceHsSheet> {
  final _motifController = TextEditingController();
  final _choisis = <String>{};
  String? _siteId;
  late DateTime _debut;
  late DateTime _fin;
  bool _envoi = false;
  String? _erreur;

  static final _formatDateHeure = DateFormat('dd/MM/yyyy HH:mm');

  @override
  void initState() {
    super.initState();
    final now = DateTime.now();
    // Par défaut : aujourd'hui 20:00 → 23:00 (modifiable librement, y compris J+1).
    _debut = DateTime(now.year, now.month, now.day, 20, 0);
    _fin = DateTime(now.year, now.month, now.day, 23, 0);
  }

  @override
  void dispose() {
    _motifController.dispose();
    super.dispose();
  }

  Future<void> _choisirDateHeure({required bool estDebut}) async {
    final base = estDebut ? _debut : _fin;
    final now = DateTime.now();
    final premierJour = DateTime(now.year, now.month, now.day);
    final date = await showDatePicker(
      context: context,
      initialDate: base.isBefore(premierJour) ? premierJour : base,
      firstDate: premierJour,
      lastDate: premierJour.add(const Duration(days: 7)),
    );
    if (date == null || !mounted) return;
    final heure = await showTimePicker(
      context: context,
      initialTime: TimeOfDay.fromDateTime(base),
    );
    if (heure == null || !mounted) return;
    final choisi = DateTime(date.year, date.month, date.day, heure.hour, heure.minute);
    setState(() {
      if (estDebut) {
        _debut = choisi;
        if (!_fin.isAfter(_debut)) {
          _fin = _debut.add(const Duration(hours: 3));
        }
      } else {
        // Si l'heure de fin choisie le même jour est <= au début, proposer J+1.
        _fin = choisi;
      }
      _erreur = null;
    });
  }

  Future<void> _soumettre() async {
    final erreur = validerUrgenceHs(
      siteId: _siteId,
      nbBeneficiaires: _choisis.length,
      plageDebut: _debut,
      plageFin: _fin,
      motif: _motifController.text,
    );
    if (erreur != null) {
      setState(() => _erreur = erreur);
      return;
    }
    setState(() {
      _envoi = true;
      _erreur = null;
    });
    try {
      final res = await ref.read(heuresSupRepositoryProvider).ouvrirUrgenceHs(
            OuvertureUrgenceHsRequest(
              siteId: _siteId!,
              collaborateurIds: _choisis.toList(),
              plageDebut: _debut,
              plageFin: _fin,
              motif: _motifController.text.trim(),
            ),
          );
      if (!mounted) return;
      ref.invalidate(mesDemandesHeuresSupProvider);
      ref.invalidate(heuresComptesMesDemandesProvider);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            res.numeroAffiche.isEmpty
                ? 'Plage d’urgence HS ouverte.'
                : 'Plage d’urgence ${res.numeroAffiche} ouverte.',
          ),
        ),
      );
      Navigator.of(context).pop(true);
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _envoi = false;
        _erreur = estHorsLigne(e)
            ? 'Vous semblez hors ligne. Vérifiez votre connexion puis réessayez.'
            : messageErreurPresence(e, fallback: 'Ouverture d’urgence impossible.');
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final sitesAsync = ref.watch(sitesHeuresSupProvider);
    final benefAsync = ref.watch(beneficiairesPossiblesProvider);
    final bottomInset = MediaQuery.of(context).viewInsets.bottom;

    return Padding(
      padding: EdgeInsets.only(bottom: bottomInset),
      child: DraggableScrollableSheet(
        expand: false,
        initialChildSize: 0.85,
        minChildSize: 0.5,
        maxChildSize: 0.95,
        builder: (context, scrollController) => ListView(
          controller: scrollController,
          padding: const EdgeInsets.fromLTRB(20, 12, 20, 24),
          children: [
            Center(
              child: Container(
                width: 40,
                height: 4,
                margin: const EdgeInsets.only(bottom: 16),
                decoration: BoxDecoration(
                  color: AppTheme.border,
                  borderRadius: BorderRadius.circular(2),
                ),
              ),
            ),
            Row(
              children: [
                const Icon(Icons.flash_on_rounded, color: AppTheme.warning),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    'Urgence HS',
                    style: Theme.of(context)
                        .textTheme
                        .titleMedium
                        ?.copyWith(fontWeight: FontWeight.w700),
                  ),
                ),
                IconButton(
                  tooltip: 'Fermer',
                  onPressed: _envoi ? null : () => Navigator.of(context).pop(false),
                  icon: const Icon(Icons.close_rounded),
                ),
              ],
            ),
            Text(
              'Ouvrez immédiatement une plage d’heures supplémentaires d’urgence pour les membres de votre équipe.',
              style: Theme.of(context).textTheme.bodySmall?.copyWith(
                    color: AppTheme.textSecondary,
                  ),
            ),
            const SizedBox(height: 16),
            const Text('Site *', style: TextStyle(fontWeight: FontWeight.w700)),
            const SizedBox(height: 6),
            sitesAsync.when(
              loading: () => const LinearProgressIndicator(),
              error: (e, _) => EtatErreur(
                error: e,
                onRetry: () async => ref.invalidate(sitesHeuresSupProvider),
              ),
              data: (sites) {
                if (sites.isEmpty) {
                  return const Text(
                    'Aucun site disponible.',
                    style: TextStyle(color: AppTheme.textSecondary),
                  );
                }
                return DropdownButtonFormField<String>(
                  key: const Key('dropdown_urgence_site'),
                  value: sites.any((s) => s.siteId == _siteId) ? _siteId : null,
                  isExpanded: true,
                  decoration: const InputDecoration(labelText: 'Choisir un site'),
                  items: [
                    for (final s in sites)
                      DropdownMenuItem(
                        value: s.siteId,
                        child: Text(s.libelle, overflow: TextOverflow.ellipsis),
                      ),
                  ],
                  onChanged: _envoi ? null : (v) => setState(() => _siteId = v),
                );
              },
            ),
            const SizedBox(height: 16),
            Text(
              'Collaborateurs (${_choisis.length}/$maxBeneficiaires) *',
              style: const TextStyle(fontWeight: FontWeight.w700),
            ),
            const SizedBox(height: 6),
            benefAsync.when(
              loading: () => const LinearProgressIndicator(),
              error: (e, _) => EtatErreur(
                error: e,
                onRetry: () async => ref.invalidate(beneficiairesPossiblesProvider),
              ),
              data: (liste) {
                if (liste.isEmpty) {
                  return const Text(
                    'Aucun collaborateur dans votre équipe.',
                    style: TextStyle(color: AppTheme.textSecondary),
                  );
                }
                return Card(
                  margin: EdgeInsets.zero,
                  child: Column(
                    children: [
                      for (final b in liste)
                        CheckboxListTile(
                          dense: true,
                          value: _choisis.contains(b.collaborateurId),
                          title: Text(b.libelle),
                          onChanged: _envoi
                              ? null
                              : (v) => setState(() {
                                    if (v == true) {
                                      _choisis.add(b.collaborateurId);
                                    } else {
                                      _choisis.remove(b.collaborateurId);
                                    }
                                  }),
                        ),
                    ],
                  ),
                );
              },
            ),
            const SizedBox(height: 16),
            const Text('Plage horaire *', style: TextStyle(fontWeight: FontWeight.w700)),
            const SizedBox(height: 8),
            Row(
              children: [
                Expanded(
                  child: OutlinedButton.icon(
                    key: const Key('btn_urgence_debut'),
                    onPressed: _envoi ? null : () => _choisirDateHeure(estDebut: true),
                    icon: const Icon(Icons.schedule_rounded, size: 18),
                    label: Text(
                      _formatDateHeure.format(_debut),
                      overflow: TextOverflow.ellipsis,
                    ),
                  ),
                ),
                const Padding(
                  padding: EdgeInsets.symmetric(horizontal: 6),
                  child: Text('→'),
                ),
                Expanded(
                  child: OutlinedButton.icon(
                    key: const Key('btn_urgence_fin'),
                    onPressed: _envoi ? null : () => _choisirDateHeure(estDebut: false),
                    icon: const Icon(Icons.schedule_rounded, size: 18),
                    label: Text(
                      _formatDateHeure.format(_fin),
                      overflow: TextOverflow.ellipsis,
                    ),
                  ),
                ),
              ],
            ),
            const SizedBox(height: 6),
            Align(
              alignment: Alignment.centerRight,
              child: TextButton(
                onPressed: _envoi
                    ? null
                    : () => setState(() {
                          // Raccourci pratique : fin à 02:00 le lendemain (J+1).
                          _fin = DateTime(_debut.year, _debut.month, _debut.day + 1, 2, 0);
                          _erreur = null;
                        }),
                child: const Text('Fin à 02:00 (J+1)'),
              ),
            ),
            const SizedBox(height: 8),
            TextField(
              key: const Key('input_urgence_motif'),
              controller: _motifController,
              maxLines: 3,
              maxLength: 500,
              enabled: !_envoi,
              decoration: const InputDecoration(
                labelText: 'Motif d’urgence * (min. $minMotifUrgenceHs caractères)',
              ),
            ),
            if (_erreur != null) ...[
              const SizedBox(height: 8),
              Text(_erreur!, style: const TextStyle(color: AppTheme.error)),
            ],
            const SizedBox(height: 16),
            FilledButton.icon(
              key: const Key('btn_urgence_valider'),
              onPressed: _envoi ? null : _soumettre,
              icon: _envoi
                  ? const SizedBox(
                      width: 18,
                      height: 18,
                      child: CircularProgressIndicator(strokeWidth: 2),
                    )
                  : const Icon(Icons.flash_on_rounded),
              label: Text(_envoi ? 'Ouverture…' : 'Ouvrir la plage'),
            ),
          ],
        ),
      ),
    );
  }
}
