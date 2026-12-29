import 'dart:math';

import 'package:flutter/foundation.dart'
    show TargetPlatform, defaultTargetPlatform, kIsWeb, visibleForTesting;
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import 'package:intl/intl.dart';
import 'package:mobile_scanner/mobile_scanner.dart';

import '../../../core/theme/app_theme.dart';
import '../../../core/widgets/notification_action.dart';
import '../../facial/data/face_math.dart';
import '../../facial/data/face_proof.dart';
import '../../facial/data/facial_models.dart';
import '../../facial/presentation/compte_a_rebours.dart';
import '../../facial/presentation/face_verification_screen.dart';
import '../../facial/presentation/facial_pointage_banner.dart';
import '../../facial/providers/facial_controller.dart';
import '../data/fenetre_du_jour.dart';
import '../data/politique_pointage_mobile.dart';
import '../data/presence_errors.dart';
import '../data/presence_gps.dart';
import '../data/presence_models.dart';
import '../data/presence_repository.dart';
import 'fenetre_du_jour_banner.dart';
import 'justification_dialog.dart';

/// Pointage : scan QR → ENTREE/SORTIE → GPS → (visage si exigé, ADR-M09-FACE) → API.
class PointageScreen extends ConsumerStatefulWidget {
  const PointageScreen({
    super.key,
    @visibleForTesting this.scanQrOverride,
    @visibleForTesting this.capturerGpsOverride,
  });

  /// Remplace l'ouverture de la caméra QR (tests widgets uniquement).
  final Future<String?> Function(BuildContext context)? scanQrOverride;

  /// Remplace la capture GPS stabilisée (tests widgets uniquement).
  final Future<({GpsFix? position, String? error, bool locationDisabled})>
      Function()? capturerGpsOverride;

  @override
  ConsumerState<PointageScreen> createState() => _PointageScreenState();
}

enum _PointageStep { scan, type, submitting, result }

class _PointageScreenState extends ConsumerState<PointageScreen>
    with WidgetsBindingObserver {
  _PointageStep _step = _PointageStep.scan;
  String? _qrToken;
  TypePointage? _type;
  TypePointage? _dernierTypeValide;
  TypePointage? _suggestion;
  PointageResult? _result;
  bool _demandeEnvoyee = false;
  String? _error;
  bool _busy = false;
  bool _localisationDesactivee = false;
  bool _forcerGpsFrais = false;
  String _statutSoumission = 'Enregistrement du pointage…';
  final PrechauffageGps _prechauffageGps = PrechauffageGps();

  /// Fin du blocage après 3 échecs faciaux (D-P10), venue de `GET /moi`, du 3e rejet ou d'un 409.
  DateTime? _bloqueJusqua;

  /// Dernier pointage rejeté de la session : base d'une demande manuelle pendant le blocage (D-P04).
  String? _dernierRejetId;

  /// Horaire du jour du site scanné (D-P16.c) : bandeau et message d'erreur éventuel.
  FenetreDuJour? _fenetre;
  bool _fenetreEnChargement = false;
  String? _fenetreErreur;

  /// Politique effective de pointage (D-P44), repli sur [PolitiquePointageMobile.standard].
  PolitiquePointageMobile _politique = PolitiquePointageMobile.standard;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _verifierLocalisation();
    _chargerPolitiqueEffective();
    _loadSuggestion();
    _chargerEtatFacial();
  }

  @override
  void dispose() {
    _prechauffageGps.arreter();
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _verifierLocalisation();
    }
  }

  Future<void> _verifierLocalisation() async {
    final etat = await PresenceGps.etatService();
    if (!mounted) return;
    final desactivee = etat == EtatServiceLocalisation.desactive;
    if (desactivee != _localisationDesactivee) {
      setState(() {
        _localisationDesactivee = desactivee;
        if (!desactivee && _error != null && _error!.contains('localisation')) {
          _error = null;
        }
      });
    }
  }

  Future<void> _ouvrirReglagesLocalisation() async {
    final ouvert = await PresenceGps.ouvrirReglagesLocalisation();
    if (!mounted) return;
    if (!ouvert) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text(
            'Impossible d’ouvrir les réglages automatiquement. Activez la localisation dans les paramètres du téléphone.',
          ),
        ),
      );
    }
  }

  Future<void> _proposerActivationLocalisation() async {
    await showDialog<void>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: const Text('Localisation désactivée'),
        content: const Text(
          'La localisation (GPS) doit être activée sur votre téléphone pour pouvoir pointer.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(),
            child: const Text('Annuler'),
          ),
          FilledButton.icon(
            key: const Key('btn_dialog_ouvrir_localisation'),
            onPressed: () async {
              Navigator.of(dialogContext).pop();
              await _ouvrirReglagesLocalisation();
            },
            icon: const Icon(Icons.location_on_rounded),
            label: const Text('Ouvrir la localisation'),
          ),
        ],
      ),
    );
  }

  bool get _estBloque => _bloqueJusqua != null && _bloqueJusqua!.isAfter(DateTime.now());

  Future<void> _chargerEtatFacial() async {
    final ctrl = ref.read(facialControllerProvider.notifier);
    await ctrl.rafraichir();
    if (!mounted) return;
    final etat = ref.read(facialControllerProvider).etat;
    if (etat != null && etat.estBloque(DateTime.now())) {
      setState(() => _bloqueJusqua = etat.bloqueJusquA);
      await _retrouverDernierRejet();
    }
  }

  /// Redémarrage pendant le blocage : retrouve le dernier rejet du jour pour la demande manuelle (D-P10.3).
  Future<void> _retrouverDernierRejet() async {
    if (_dernierRejetId != null) return;
    try {
      final liste = await ref.read(presenceRepositoryProvider).mesPointages(size: 20);
      final rejet = dernierRejetPourBlocage(liste, DateTime.now(), bloqueJusquA: _bloqueJusqua);
      if (mounted && rejet != null) setState(() => _dernierRejetId = rejet.id);
    } catch (_) {
      // Repli : bouton vers la liste des pointages manuels.
    }
  }

  void _appliquerPolitique(PolitiquePointageMobile politique) {
    _politique = politique;
    if (_dernierTypeValide != null) {
      _suggestion = _politique.suggestionSelonPolitique(_dernierTypeValide);
    } else if (_politique.estPointageUnique) {
      _suggestion = TypePointage.entree;
    }
    if (_politique.estPointageUnique) {
      _type = TypePointage.entree;
    } else if (_type != null && !_politique.typeAutorise(_type!)) {
      _type = _suggestion;
    }
  }

  Future<void> _chargerPolitiqueEffective({String? siteId}) async {
    final politique = await ref
        .read(presenceRepositoryProvider)
        .fetchPolitiqueEffective(siteId: siteId);
    if (!mounted) return;
    setState(() => _appliquerPolitique(politique));
  }

  Future<void> _loadSuggestion() async {
    try {
      final list =
          await ref.read(presenceRepositoryProvider).mesPointages(size: 5);
      PointageHistoriqueItem? lastValide;
      for (final e in list) {
        if (PointageStatut.estValide(e.statut)) {
          lastValide = e;
          break;
        }
      }
      if (!mounted || lastValide == null) return;
      final last = TypePointage.tryParse(lastValide.type);
      setState(() {
        _dernierTypeValide = last;
        _suggestion = _politique.suggestionSelonPolitique(last);
      });
    } catch (_) {
      // Suggestion UX only — ignore réseau / service absent.
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: AppTheme.background,
      appBar: AppBar(
        backgroundColor: AppTheme.surface,
        title: const Text('Pointage'),
        actions: [
          IconButton(
            tooltip: 'Pointages manuels',
            onPressed: () => context.push('/pointage/manuel'),
            icon: const Icon(Icons.edit_calendar_rounded),
          ),
          if (ref.watch(facialControllerProvider.select((s) => s.afficherEntreeProfil)))
            IconButton(
              tooltip: 'Vérification faciale',
              onPressed: () => context.push('/facial/mon-visage'),
              icon: const Icon(Icons.face_rounded),
            ),
          const NotificationActionBadge(),
        ],
      ),
      body: SafeArea(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            children: [
              const FacialPointageBanner(),
              if (_localisationDesactivee) ...[
                _LocalisationDesactiveeBanner(
                  onOuvrir: _ouvrirReglagesLocalisation,
                ),
                const SizedBox(height: 16),
              ],
              _StepIndicator(step: _stepIndex),
              const SizedBox(height: 24),
              Expanded(child: _buildContent()),
            ],
          ),
        ),
      ),
    );
  }

  int get _stepIndex {
    switch (_step) {
      case _PointageStep.scan:
        return 1;
      case _PointageStep.type:
      case _PointageStep.submitting:
        return 2;
      case _PointageStep.result:
        return 3;
    }
  }

  Widget _buildContent() {
    if (_estBloque && (_step == _PointageStep.scan || _step == _PointageStep.type)) {
      return _buildBlocage();
    }
    switch (_step) {
      case _PointageStep.scan:
        return _StepCard(
          icon: Icons.qr_code_scanner_rounded,
          iconBg: AppTheme.primarySurface,
          iconColor: AppTheme.primary,
          title: 'Scanner le QR Code',
          subtitle:
              'Scannez le code QR du site de pointage, puis choisissez le type de pointage.',
          action: FilledButton.icon(
            onPressed: _busy ? null : () => _startQrScan(context),
            icon: const Icon(Icons.camera_alt_rounded),
            label: const Text('Lancer le scanner'),
          ),
        );
      case _PointageStep.type:
        return _buildTypeChoice();
      case _PointageStep.submitting:
        return Center(
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              const CircularProgressIndicator(),
              const SizedBox(height: 16),
              Text(_statutSoumission),
            ],
          ),
        );
      case _PointageStep.result:
        return _buildResult();
    }
  }

  Widget _buildBlocage() {
    return _StepCard(
      icon: Icons.lock_clock_rounded,
      iconBg: AppTheme.errorSurface,
      iconColor: AppTheme.error,
      title: 'Pointage bloqué',
      subtitle: 'Trop d’échecs de vérification du visage. Nouvelle tentative possible dans :',
      extra: CompteARebours(
        fin: _bloqueJusqua!,
        onTermine: () {
          if (mounted) setState(() => _bloqueJusqua = null);
        },
      ),
      action: _boutonsManuel(),
    );
  }

  /// Identifiant du refus sur lequel demander un pointage manuel : seulement si le serveur l'a déclaré
  /// rattrapable (`manuel_possible`, D-P22.a), sinon `null` (aucune décision locale).
  String? get _rejetRattrapableId {
    final r = _result;
    if (r != null && r.isRejet) {
      // Refus courant : rattrapable seulement si le serveur le déclare ; sinon pas de repli sur un ancien refus.
      return r.manuelPossible && r.id != null ? r.id : null;
    }
    return _dernierRejetId;
  }

  /// D-P04 : demande de pointage manuel (sur le dernier rejet) ou accès à la liste des demandes.
  Widget _boutonsManuel() {
    final rejetId = _rejetRattrapableId;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (rejetId != null)
          FilledButton.icon(
            onPressed: _demandeEnvoyee || _busy ? null : _demanderPointageManuel,
            icon: const Icon(Icons.edit_calendar_rounded),
            label: Text(_demandeEnvoyee ? 'Demande envoyée' : 'Demander un pointage manuel'),
          )
        else
          OutlinedButton.icon(
            onPressed: () => context.push('/pointage/manuel'),
            icon: const Icon(Icons.edit_calendar_rounded),
            label: const Text('Pointages manuels'),
          ),
      ],
    );
  }

  Widget _buildTypeChoice() {
    return LayoutBuilder(
      builder: (context, constraints) => SingleChildScrollView(
        child: ConstrainedBox(
          constraints: BoxConstraints(minHeight: constraints.maxHeight),
          child: IntrinsicHeight(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text(
                  'Type de pointage',
                  style: Theme.of(context)
                      .textTheme
                      .titleMedium
                      ?.copyWith(fontWeight: FontWeight.w700),
                  textAlign: TextAlign.center,
                ),
                const SizedBox(height: 12),
                _buildFenetre(),
                const SizedBox(height: 8),
                Text(
                  'Votre position GPS sera envoyée au serveur (contrôle dans le périmètre du site).',
                  style: Theme.of(context).textTheme.bodySmall,
                  textAlign: TextAlign.center,
                ),
                if (_politique.estPointageUnique) ...[
                  const SizedBox(height: 12),
                  Container(
                    key: const Key('banner_presence_journaliere'),
                    width: double.infinity,
                    padding: const EdgeInsets.all(12),
                    decoration: BoxDecoration(
                      color: AppTheme.primarySurface,
                      borderRadius: BorderRadius.circular(AppTheme.radius),
                    ),
                    child: const Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Icon(
                          Icons.info_outline_rounded,
                          color: AppTheme.primaryDark,
                          size: 20,
                        ),
                        SizedBox(width: 10),
                        Expanded(
                          child: Text(
                            'Mode présence journalière : un seul pointage d’entrée suffit aujourd’hui.',
                            style: TextStyle(
                              color: AppTheme.primaryDark,
                              fontWeight: FontWeight.w500,
                              fontSize: 13,
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ] else if (_suggestion != null) ...[
                  const SizedBox(height: 12),
                  Text(
                    _politique.pausesActivees && _dernierTypeValide == TypePointage.entree
                        ? 'Suggestion : Sortie ou Début pause (dernier pointage : Entrée)'
                        : _dernierTypeValide != null
                            ? 'Suggestion : ${_suggestion!.libelle} (dernier pointage : ${_dernierTypeValide!.libelle})'
                            : 'Suggestion : ${_suggestion!.libelle}',
                    style: Theme.of(context).textTheme.labelMedium?.copyWith(
                          color: AppTheme.primary,
                        ),
                    textAlign: TextAlign.center,
                  ),
                ],
                if (_politique.afficherNotePauseAuto) ...[
                  const SizedBox(height: 10),
                  Text(
                    'Une pause automatique de ${_politique.pauseAutoDeduiteMinutes} min est déduite sur votre journée.',
                    key: const Key('note_pause_auto'),
                    style: Theme.of(context)
                        .textTheme
                        .bodySmall
                        ?.copyWith(color: AppTheme.textSecondary),
                    textAlign: TextAlign.center,
                  ),
                ],
                const SizedBox(height: 24),
                ..._buildGrilleTypes(),
                if (_error != null) ...[
                  const SizedBox(height: 16),
                  Text(
                    _error!,
                    style: Theme.of(context)
                        .textTheme
                        .bodySmall
                        ?.copyWith(color: AppTheme.error),
                    textAlign: TextAlign.center,
                  ),
                ],
                const Spacer(),
                const SizedBox(height: 16),
                FilledButton.icon(
                  onPressed: _type == null || _busy ? null : _submitPointage,
                  icon: const Icon(Icons.my_location_rounded),
                  label: const Text('Pointer avec ma position'),
                ),
                const SizedBox(height: 8),
                TextButton(
                  onPressed: _busy
                      ? null
                      : () {
                          _prechauffageGps.arreter();
                          setState(() {
                            _step = _PointageStep.scan;
                            _qrToken = null;
                            _type = null;
                            _error = null;
                            _fenetre = null;
                            _fenetreErreur = null;
                            _fenetreEnChargement = false;
                          });
                        },
                  child: const Text('Rescanner'),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildBoutonType(
    TypePointage type, {
    String? labelOverride,
    bool pleinLargeur = false,
  }) {
    final (key, icon) = switch (type) {
      TypePointage.entree => (const Key('btn_type_entree'), Icons.login_rounded),
      TypePointage.debutPause => (
          const Key('btn_type_debut_pause'),
          Icons.pause_circle_outline_rounded,
        ),
      TypePointage.finPause => (
          const Key('btn_type_fin_pause'),
          Icons.play_circle_outline_rounded,
        ),
      TypePointage.sortie => (const Key('btn_type_sortie'), Icons.logout_rounded),
    };
    final bouton = _TypeButton(
      key: key,
      label: labelOverride ?? type.libelle,
      icon: icon,
      selected: _type == type,
      suggested: _suggestion == type,
      onTap: () => setState(() => _type = type),
    );
    return pleinLargeur ? bouton : Expanded(child: bouton);
  }

  List<Widget> _buildGrilleTypes() {
    if (_politique.estPointageUnique) {
      return [
        _buildBoutonType(
          TypePointage.entree,
          labelOverride: 'Entrée (Présence journalière)',
          pleinLargeur: true,
        ),
      ];
    }
    final types = _politique.typesAffiches;
    final lignes = <Widget>[];
    for (var i = 0; i < types.length; i += 2) {
      if (i > 0) lignes.add(const SizedBox(height: 12));
      final premier = types[i];
      if (i + 1 < types.length) {
        final second = types[i + 1];
        lignes.add(
          Row(
            children: [
              _buildBoutonType(premier),
              const SizedBox(width: 12),
              _buildBoutonType(second),
            ],
          ),
        );
      } else {
        lignes.add(Row(children: [_buildBoutonType(premier)]));
      }
    }
    return lignes;
  }

  Widget _buildFenetre() {
    if (_fenetreEnChargement) return const LinearProgressIndicator();
    final f = _fenetre;
    if (f != null) return FenetreDuJourBanner(fenetre: f);
    final erreur = _fenetreErreur;
    if (erreur != null) {
      return Text(
        erreur,
        style: Theme.of(context).textTheme.bodySmall?.copyWith(color: AppTheme.textSecondary),
        textAlign: TextAlign.center,
      );
    }
    return const SizedBox.shrink();
  }

  Widget _buildResult() {
    final result = _result;
    final ok = result?.isValide == true;
    final ts = result?.serverTs;
    final tsLabel = ts == null
        ? null
        : DateFormat('dd/MM/yyyy HH:mm:ss').format(ts.toLocal());

    final typeLabel = _type == null ? null : 'Type : ${_type!.libelle}';

    final blocage = result?.bloqueJusquA;
    final echecs = result?.echecsConsecutifs;
    final echecFacial = result?.statut == PointageStatut.rejeteVisageNonReconnu ||
        result?.statut == PointageStatut.rejeteVivacite;
    final title = ok ? 'Pointage validé' : 'Pointage refusé';
    final subtitle = ok
        ? [
            if (typeLabel != null) typeLabel,
            if (tsLabel != null) 'Heure serveur : $tsLabel',
            if (result?.siteLibelle != null) 'Site : ${result!.siteLibelle}',
            if (result?.distanceMetres != null)
              'Distance : ${formatDistancePointage(result!.distanceMetres!)}',
            if (result?.sansVerificationFaciale == true)
              'Pointage enregistré sans vérification faciale.',
          ].whereType<String>().join('\n')
        : [
            messageMotifPointage(
              result?.statut,
              motifServeur: result?.motifRejet,
            ),
            if (result?.distanceMetres != null)
              'Distance mesurée : ${formatDistancePointage(result!.distanceMetres!)}',
            if (result?.accuracyMetres != null)
              'Précision GPS : ±${result!.accuracyMetres!.toStringAsFixed(0)} m',
            if (echecFacial && echecs != null && blocage == null) 'Échec facial $echecs sur 3.',
            if (blocage != null) 'Pointage bloqué après 3 échecs faciaux.',
          ].join('\n');

    return _StepCard(
      icon: ok ? Icons.check_circle_rounded : Icons.cancel_rounded,
      iconBg: ok ? AppTheme.successSurface : AppTheme.errorSurface,
      iconColor: ok ? AppTheme.success : AppTheme.error,
      title: title,
      subtitle: subtitle.isEmpty ? (ok ? 'Enregistré.' : 'Refusé.') : subtitle,
      extra: blocage != null && blocage.isAfter(DateTime.now()) ? CompteARebours(fin: blocage) : null,
      action: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          // D-P22.a : bouton seulement si le serveur déclare le refus rattrapable, sinon la raison en clair.
          if (!ok && result != null && result.id != null && result.manuelPossible) ...[
            FilledButton.icon(
              onPressed: _demandeEnvoyee || _busy ? null : _demanderPointageManuel,
              icon: const Icon(Icons.edit_calendar_rounded),
              label: Text(
                _demandeEnvoyee ? 'Demande envoyée' : 'Demander un pointage manuel',
              ),
            ),
            const SizedBox(height: 8),
          ] else if (!ok && result?.manuelImpossibleMotif != null) ...[
            Text(
              'Pointage manuel impossible : ${result!.manuelImpossibleMotif}.',
              key: const Key('manuel_impossible_motif'),
              style: Theme.of(context).textTheme.bodySmall,
              textAlign: TextAlign.center,
            ),
            const SizedBox(height: 8),
          ],
          OutlinedButton(
            onPressed: _reset,
            child: const Text('Nouveau pointage'),
          ),
        ],
      ),
    );
  }

  Future<void> _demanderPointageManuel() async {
    final rejetId = _rejetRattrapableId;
    if (rejetId == null) return;
    final justification = await showDialog<String>(
      context: context,
      builder: (_) => const JustificationPointageDialog(),
    );
    if (justification == null || !mounted) return;
    setState(() => _busy = true);
    try {
      final demande = await ref.read(presenceRepositoryProvider).demanderPointageManuel(
            pointageRejeteId: rejetId,
            justification: justification,
          );
      if (!mounted) return;
      setState(() => _demandeEnvoyee = true);
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Demande envoyée à ${demande.valideurLibelle} pour validation.')),
      );
    } catch (e) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(messageErreurPresence(e, fallback: 'Envoi de la demande impossible.')),
          backgroundColor: AppTheme.error,
        ),
      );
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _reset() {
    _prechauffageGps.arreter();
    setState(() {
      _step = _PointageStep.scan;
      _qrToken = null;
      _fenetre = null;
      _fenetreErreur = null;
      _fenetreEnChargement = false;
      _type = null;
      _result = null;
      _error = null;
      _busy = false;
      _demandeEnvoyee = false;
    });
    _chargerPolitiqueEffective();
    _loadSuggestion();
    _chargerEtatFacial();
  }

  Future<void> _startQrScan(BuildContext context) async {
    setState(() => _error = null);
    final etatLoc = await PresenceGps.etatService();
    if (!mounted) return;
    if (etatLoc == EtatServiceLocalisation.desactive) {
      setState(() => _localisationDesactivee = true);
      await _proposerActivationLocalisation();
      return;
    }
    if (_localisationDesactivee) {
      setState(() => _localisationDesactivee = false);
    }
    if (!context.mounted) return;
    final scanOverride = widget.scanQrOverride;
    final result = scanOverride != null
        ? await scanOverride(context)
        : await showModalBottomSheet<String>(
            context: context,
            isScrollControlled: true,
            backgroundColor: Colors.black,
            shape: const RoundedRectangleBorder(
              borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
            ),
            builder: (sheetContext) {
              var closed = false;
              return SizedBox(
                height: MediaQuery.of(sheetContext).size.height * 0.7,
                child: Stack(
                  children: [
                    MobileScanner(
                      onDetect: (capture) {
                        if (closed) return;
                        final barcodes = capture.barcodes;
                        final raw = barcodes.isNotEmpty
                            ? barcodes.first.rawValue
                            : null;
                        if (raw == null || raw.trim().isEmpty) return;
                        closed = true;
                        Navigator.pop(sheetContext, raw.trim());
                      },
                    ),
                    Positioned(
                      top: 12,
                      right: 12,
                      child: IconButton(
                        tooltip: 'Fermer',
                        style: IconButton.styleFrom(backgroundColor: Colors.black54),
                        onPressed: () => Navigator.pop(sheetContext),
                        icon: const Icon(Icons.close, color: Colors.white),
                      ),
                    ),
                  ],
                ),
              );
            },
          );

    if (!mounted || result == null) return;
    setState(() {
      _qrToken = result;
      _step = _PointageStep.type;
      _type = _politique.estPointageUnique ? TypePointage.entree : _suggestion;
    });
    _prechauffageGps.demarrer();
    _chargerFenetre(result);
  }

  /// Charge l'horaire du jour du site scanné. Un échec n'empêche pas de pointer (le serveur tranche).
  Future<void> _chargerFenetre(String token) async {
    setState(() {
      _fenetre = null;
      _fenetreErreur = null;
      _fenetreEnChargement = true;
    });
    try {
      final f = await ref.read(presenceRepositoryProvider).fenetreDuJour(token);
      if (!mounted || _qrToken != token) return;
      setState(() {
        _fenetre = f;
        _fenetreEnChargement = false;
        _appliquerPolitique(f.politiquePointage);
        if (_step == _PointageStep.type &&
            (_type == null || !_politique.typeAutorise(_type!))) {
          _type = _politique.estPointageUnique ? TypePointage.entree : _suggestion;
        }
      });
    } catch (e) {
      if (!mounted || _qrToken != token) return;
      setState(() {
        _fenetreEnChargement = false;
        _fenetreErreur = estHorsLigne(e)
            ? 'Hors ligne : horaire du site indisponible.'
            : messageErreurPresence(e, fallback: 'Horaire du site indisponible.');
      });
    }
  }

  Future<void> _submitPointage() async {
    final token = _qrToken;
    final type = _type;
    if (token == null || type == null) return;

    setState(() {
      _busy = true;
      _error = null;
      _statutSoumission = 'Stabilisation de la position GPS…';
      _step = _PointageStep.submitting;
    });

    final gpsOverride = widget.capturerGpsOverride;
    final gps = gpsOverride != null
        ? await gpsOverride()
        : await PresenceGps.capturerPositionStabilisee(
            prechauffage: _prechauffageGps,
            forcerFrais: _forcerGpsFrais,
          );
    if (!mounted) return;
    setState(() => _statutSoumission = 'Enregistrement du pointage…');
    // D-P38 : pour une borne écran dynamique (QR 30 s) en intérieur, si la localisation est activée
    // mais le signal GPS est bloqué, on laisse le serveur trancher (le QR dynamique prouve la présence).
    final borneSansSignalAutorisee = gps.position == null &&
        !gps.locationDisabled &&
        PointageRequest.estQrDynamique(token);
    if (gps.position == null && !borneSansSignalAutorisee) {
      setState(() {
        _busy = false;
        _step = _PointageStep.type;
        _error = gps.error ?? 'GPS requis pour pointer.';
        if (gps.locationDisabled) _localisationDesactivee = true;
      });
      if (gps.locationDisabled) {
        await _proposerActivationLocalisation();
      }
      return;
    }
    if (_localisationDesactivee) {
      setState(() => _localisationDesactivee = false);
    }

    final pos = gps.position;
    final facial = ref.read(facialControllerProvider);
    final ctrl = ref.read(facialControllerProvider.notifier);

    // Un retrait de consentement en attente part avant toute autre requête (D-P07.d).
    await ctrl.vider();
    if (!mounted) return;

    // Étape visage après le GPS, puis envoi immédiat (QR de borne valable 30 s +/- 1 fenêtre).
    FaceProof? preuve;
    if (controleFacialRequis(
      facial.etat,
      gabaritLocal: facial.gabaritLocal,
      plateformeNative: ctrl.plateformeNative,
    )) {
      if (facial.etat!.estBloque(DateTime.now())) {
        setState(() {
          _busy = false;
          _step = _PointageStep.type;
          _bloqueJusqua = facial.etat!.bloqueJusquA;
        });
        return;
      }
      preuve = await Navigator.of(context).push<FaceProof>(
        MaterialPageRoute(
          fullscreenDialog: true,
          builder: (_) => const FaceVerificationScreen(),
        ),
      );
      if (!mounted) return;
      if (preuve == null) {
        // Annulé par l'utilisateur : aucun pointage envoyé.
        setState(() {
          _busy = false;
          _step = _PointageStep.type;
        });
        return;
      }
    }

    final deviceId = await ctrl.deviceIdPourPointage();
    if (!mounted) return;
    final request = PointageRequest(
      qrToken: token,
      type: type,
      latitude: pos?.latitude,
      longitude: pos?.longitude,
      accuracyMeters: pos?.accuracyMeters,
      clientTimestamp: DateTime.now().toUtc(),
      deviceId: deviceId,
      idempotencyKey: _newIdempotencyKey(),
      positionSimulee: pos?.isMock ?? false,
      plateforme: plateformeApi(
        web: kIsWeb,
        ios: defaultTargetPlatform == TargetPlatform.iOS,
      ),
      scoreFacial: preuve?.score,
      vivaciteReussie: preuve?.vivacite,
      modeleFacialVersion: (preuve?.aPreuve ?? false) ? FaceModelInfo.version : null,
    );

    try {
      final result =
          await ref.read(presenceRepositoryProvider).creerPointage(request);
      if (!mounted) return;
      setState(() {
        _busy = false;
        _result = result;
        _step = _PointageStep.result;
        _forcerGpsFrais = result.statut == PointageStatut.rejeteHorsZone ||
            result.statut == PointageStatut.rejetePrecisionGps;
        // Seul le serveur dit si le refus est rattrapable par un pointage manuel (D-P22.a).
        if (result.manuelPossible && result.id != null) {
          _dernierRejetId = result.id;
        }
        if (result.bloqueJusquA != null) _bloqueJusqua = result.bloqueJusquA;
      });
      if (preuve != null) ctrl.rafraichir();
    } catch (e) {
      if (!mounted) return;
      final blocage = blocageVisageJusqua(e);
      final pauseDesactivee = codeErreurPresence(e) == 'PAUSE_DESACTIVEE';
      setState(() {
        _busy = false;
        _step = _PointageStep.type;
        if (blocage != null) {
          _bloqueJusqua = blocage;
        } else {
          _error = messageErreurPresence(e);
          if (pauseDesactivee) {
            _type = null;
          }
        }
      });
      if (blocage != null) _retrouverDernierRejet();
      if (pauseDesactivee) {
        _chargerPolitiqueEffective(siteId: _fenetre?.siteId);
      }
    }
  }

  String _newIdempotencyKey() {
    final r = Random.secure();
    final bytes = List<int>.generate(16, (_) => r.nextInt(256));
    bytes[6] = (bytes[6] & 0x0f) | 0x40;
    bytes[8] = (bytes[8] & 0x3f) | 0x80;
    String hex(int b) => b.toRadixString(16).padLeft(2, '0');
    final h = bytes.map(hex).join();
    return '${h.substring(0, 8)}-${h.substring(8, 12)}-'
        '${h.substring(12, 16)}-${h.substring(16, 20)}-${h.substring(20)}';
  }
}

class _TypeButton extends StatelessWidget {
  const _TypeButton({
    super.key,
    required this.label,
    required this.icon,
    required this.selected,
    required this.suggested,
    required this.onTap,
  });

  final String label;
  final IconData icon;
  final bool selected;
  final bool suggested;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: selected ? AppTheme.primarySurface : AppTheme.surface,
      borderRadius: BorderRadius.circular(16),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(16),
        child: Container(
          padding: const EdgeInsets.symmetric(vertical: 20),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(16),
            border: Border.all(
              color: selected
                  ? AppTheme.primary
                  : (suggested ? AppTheme.primaryLight : AppTheme.border),
              width: selected ? 2 : 1,
            ),
          ),
          child: Column(
            children: [
              Icon(
                icon,
                size: 32,
                color: selected ? AppTheme.primary : AppTheme.textSecondary,
              ),
              const SizedBox(height: 8),
              Text(
                label,
                style: TextStyle(
                  fontWeight: FontWeight.w700,
                  color: selected ? AppTheme.primary : AppTheme.textPrimary,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _StepIndicator extends StatelessWidget {
  final int step;
  const _StepIndicator({required this.step});

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        _StepDot(label: 'QR', active: step >= 1, done: step > 1),
        Expanded(
          child: Container(
            height: 1,
            color: step > 1 ? AppTheme.primary : AppTheme.border,
          ),
        ),
        _StepDot(label: 'Type + GPS', active: step >= 2, done: step > 2),
        Expanded(
          child: Container(
            height: 1,
            color: step > 2 ? AppTheme.primary : AppTheme.border,
          ),
        ),
        _StepDot(label: 'Résultat', active: step >= 3, done: false),
      ],
    );
  }
}

class _StepDot extends StatelessWidget {
  final String label;
  final bool active;
  final bool done;
  const _StepDot({
    required this.label,
    required this.active,
    required this.done,
  });

  @override
  Widget build(BuildContext context) {
    return Column(
      children: [
        Container(
          width: 32,
          height: 32,
          decoration: BoxDecoration(
            shape: BoxShape.circle,
            color: active ? AppTheme.primary : AppTheme.border,
          ),
          child: Icon(
            done ? Icons.check_rounded : Icons.circle,
            size: done ? 18 : 10,
            color: Colors.white,
          ),
        ),
        const SizedBox(height: 4),
        Text(
          label,
          style: TextStyle(
            fontSize: 11,
            color: active ? AppTheme.primary : AppTheme.textSecondary,
            fontWeight: active ? FontWeight.w600 : FontWeight.w400,
          ),
        ),
      ],
    );
  }
}

class _StepCard extends StatelessWidget {
  final IconData icon;
  final Color iconBg;
  final Color iconColor;
  final String title;
  final String subtitle;
  final Widget? extra;
  final Widget action;

  const _StepCard({
    required this.icon,
    required this.iconBg,
    required this.iconColor,
    required this.title,
    required this.subtitle,
    this.extra,
    required this.action,
  });

  @override
  Widget build(BuildContext context) {
    return Center(
      child: SingleChildScrollView(
        child: Column(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            Container(
              width: 96,
              height: 96,
              decoration: BoxDecoration(color: iconBg, shape: BoxShape.circle),
              child: Icon(icon, size: 48, color: iconColor),
            ),
            const SizedBox(height: 24),
            Text(
              title,
              style: Theme.of(context)
                  .textTheme
                  .titleMedium
                  ?.copyWith(fontWeight: FontWeight.w700),
              textAlign: TextAlign.center,
            ),
            const SizedBox(height: 8),
            Text(
              subtitle,
              style: Theme.of(context).textTheme.bodySmall,
              textAlign: TextAlign.center,
            ),
            if (extra != null) ...[const SizedBox(height: 12), extra!],
            const SizedBox(height: 36),
            SizedBox(width: double.infinity, child: action),
          ],
        ),
      ),
    );
  }
}

class _LocalisationDesactiveeBanner extends StatelessWidget {
  const _LocalisationDesactiveeBanner({required this.onOuvrir});

  final VoidCallback onOuvrir;

  @override
  Widget build(BuildContext context) {
    return Container(
      key: const Key('banner_localisation_desactivee'),
      width: double.infinity,
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(
        color: AppTheme.warningSurface,
        borderRadius: BorderRadius.circular(AppTheme.radius),
        border: Border.all(color: AppTheme.warning.withValues(alpha: 0.35)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              const Icon(Icons.location_off_rounded, color: AppTheme.warning),
              const SizedBox(width: 10),
              Expanded(
                child: Text(
                  'Localisation désactivée. Activez le GPS sur votre téléphone pour pouvoir pointer.',
                  style: Theme.of(context).textTheme.bodySmall?.copyWith(
                        color: AppTheme.textPrimary,
                        fontWeight: FontWeight.w600,
                      ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 10),
          FilledButton.icon(
            key: const Key('btn_ouvrir_localisation'),
            onPressed: onOuvrir,
            icon: const Icon(Icons.location_on_rounded, size: 18),
            label: const Text('Ouvrir la localisation'),
          ),
        ],
      ),
    );
  }
}
