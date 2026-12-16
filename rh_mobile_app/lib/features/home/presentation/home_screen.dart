import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:go_router/go_router.dart';
import '../../auth/presentation/profile_screen.dart';
import '../../facial/data/facial_models.dart';
import '../../facial/providers/facial_controller.dart';
import '../../../core/theme/app_theme.dart';
import '../../../core/widgets/notification_action.dart';
import '../../demandes_admin/data/demande_admin_models.dart';
import '../../demandes_admin/presentation/demandes_admin_list_screen.dart';
import '../../demandes_admin/presentation/ro_validation_screen.dart';
import '../../../features/auth/providers/collaborateur_notifier.dart';
import '../../../features/auth/providers/auth_notifier.dart';
import '../../evaluations/data/evaluation_repository.dart';
import '../../a_valider/providers/a_valider_providers.dart';
import '../../dossier/providers/dossier_providers.dart';
import '../../workflow/data/workflow_models.dart';
import '../../workflow/providers/workflow_providers.dart';

class HomeScreen extends ConsumerStatefulWidget {
  const HomeScreen({super.key});

  @override
  ConsumerState<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends ConsumerState<HomeScreen> {
  @override
  void initState() {
    super.initState();
    // Vérification faciale : GET /moi en arrière-plan, jamais bloquant pour l'accueil.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) ref.read(facialControllerProvider.notifier).demarrer();
    });
  }

  @override
  Widget build(BuildContext context) {
    // Consentement ou reconsentement imposé à la connexion (D-P07) : écran empilé sur l'accueil.
    ref.listen<FacialRoute>(
      facialControllerProvider.select((s) => s.decision.route),
      (prev, next) {
        if (next != FacialRoute.aucune && prev != next) {
          context.push('/facial/consentement');
        }
      },
    );
    return Scaffold(
      backgroundColor: AppTheme.background,
      appBar: AppBar(
        backgroundColor: AppTheme.surface,
        elevation: 0,
        title: Row(
          children: [
            Text(
              'RH Connect',
              style: Theme.of(context).textTheme.titleLarge?.copyWith(
                fontWeight: FontWeight.w700,
                color: AppTheme.textPrimary,
              ),
            ),
          ],
        ),
        actions: [
          const NotificationActionBadge(),
          // Profile menu
          PopupMenuButton<String>(
            tooltip: 'Mon compte',
            offset: const Offset(0, 45),
            child: Container(
              padding: const EdgeInsets.all(2),
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                border: Border.all(color: AppTheme.border, width: 1.5),
              ),
              child: CircleAvatar(
                radius: 18,
                backgroundColor: AppTheme.primarySurface,
                child: Text(
                  ref.watch(collaborateurNotifierProvider).valueOrNull?.initiales ?? '?',
                  style: const TextStyle(
                    color: AppTheme.primary,
                    fontSize: 15,
                    fontWeight: FontWeight.w700,
                  ),
                ),
              ),
            ),
            itemBuilder:
                (context) => [
                  PopupMenuItem(
                    value: 'profile',
                    child: Row(
                      children: [
                        Container(
                          padding: const EdgeInsets.all(8),
                          decoration: BoxDecoration(
                            color: AppTheme.primarySurface,
                            borderRadius: BorderRadius.circular(8),
                          ),
                          child: Icon(
                            Icons.person_outline,
                            size: 20,
                            color: AppTheme.primary,
                          ),
                        ),
                        const SizedBox(width: 12),
                        const Text(
                          'Mon profil',
                          style: TextStyle(fontWeight: FontWeight.w500),
                        ),
                      ],
                    ),
                  ),
                  const PopupMenuDivider(height: 1),
                  PopupMenuItem(
                    value: 'logout',
                    child: Row(
                      children: [
                        Container(
                          padding: const EdgeInsets.all(8),
                          decoration: BoxDecoration(
                            color: AppTheme.errorSurface,
                            borderRadius: BorderRadius.circular(8),
                          ),
                          child: const Icon(
                            Icons.logout,
                            size: 20,
                            color: AppTheme.error,
                          ),
                        ),
                        const SizedBox(width: 12),
                        const Text(
                          'Déconnexion',
                          style: TextStyle(
                            color: AppTheme.error,
                            fontWeight: FontWeight.w500,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
            onSelected: (value) {
              if (value == 'profile') {
                Navigator.push(
                  context,
                  MaterialPageRoute(builder: (_) => const ProfileScreen()),
                );
              } else if (value == 'logout') {
                _handleLogout();
              }
            },
          ),
          const SizedBox(width: 8),
        ],
      ),
      body: const _DashboardPage(),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: () => context.push('/assistant'),
        backgroundColor: AppTheme.primary,
        foregroundColor: Colors.white,
        icon: const Icon(Icons.smart_toy_rounded),
        label: const Text('Assistant RH'),
      ),
    );
  }

  void _handleLogout() {
    ref.read(authNotifierProvider.notifier).signOut();
  }
}

// ── Dashboard Page ────────────────────────────────────────────────────────────

class _DashboardPage extends ConsumerWidget {
  const _DashboardPage();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final userAsync = ref.watch(collaborateurNotifierProvider);

    return Scaffold(
      backgroundColor: AppTheme.background,
      body: SafeArea(
        child: CustomScrollView(
          slivers: [
            // ── App Bar ──
            SliverToBoxAdapter(
              child: Container(
                color: AppTheme.surface,
                padding: const EdgeInsets.fromLTRB(20, 14, 20, 16),
                child: Row(
                  children: [
                    Expanded(
                      child: userAsync.when(
                        loading: () => const SizedBox.shrink(),
                        error: (_, __) => const SizedBox.shrink(),
                        data:
                            (user) => Column(
                              crossAxisAlignment: CrossAxisAlignment.start,
                              children: [
                                Text(
                                  'Bonjour 👋',
                                  style: Theme.of(context).textTheme.bodySmall,
                                ),
                                const SizedBox(height: 2),
                                Text(
                                  user != null
                                      ? user.nomComplet
                                      : 'Bienvenue',
                                  style: Theme.of(context).textTheme.titleLarge
                                      ?.copyWith(fontWeight: FontWeight.w700),
                                ),
                              ],
                            ),
                      ),
                    ),
                  ],
                ),
              ),
            ),

            // ── Hero Banner ──
            SliverToBoxAdapter(
              child: Builder(builder: (context) {
              // SCRUM-21 : chiffres réels du collaborateur (demandes M01), plus de valeurs figées
              // ni de mention de paie (§ 1 / § 19.6 : la paie est hors périmètre du SIRH).
              final resume = ref.watch(demandesAdminListProvider).maybeWhen(
                    data: _ResumeMois.depuis,
                    orElse: () => const _ResumeMois('—', 'Chargement de vos demandes…'),
                  );
              return Padding(
                padding: const EdgeInsets.fromLTRB(16, 16, 16, 0),
                child: Container(
                  constraints: const BoxConstraints(minHeight: 100),
                  decoration: BoxDecoration(
                    gradient: const LinearGradient(
                      colors: [AppTheme.primaryDark, AppTheme.primaryLight],
                      begin: Alignment.topLeft,
                      end: Alignment.bottomRight,
                    ),
                    borderRadius: BorderRadius.circular(20),
                  ),
                  padding: const EdgeInsets.all(20),
                  child: Row(
                    children: [
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            Text(
                              'Ce mois-ci',
                              style: Theme.of(
                                context,
                              ).textTheme.bodySmall?.copyWith(
                                color: Colors.white.withValues(alpha: 0.7),
                              ),
                            ),
                            const SizedBox(height: 4),
                            Text(
                              resume.titre,
                              style: Theme.of(
                                context,
                              ).textTheme.titleMedium?.copyWith(
                                color: Colors.white,
                                fontWeight: FontWeight.w700,
                              ),
                            ),
                            const SizedBox(height: 2),
                            Text(
                              resume.detail,
                              style: Theme.of(
                                context,
                              ).textTheme.bodySmall?.copyWith(
                                color: Colors.white.withValues(alpha: 0.65),
                                fontSize: 11,
                              ),
                            ),
                          ],
                        ),
                      ),
                      Container(
                        width: 52,
                        height: 52,
                        decoration: BoxDecoration(
                          color: Colors.white.withValues(alpha: 0.15),
                          borderRadius: BorderRadius.circular(16),
                        ),
                        child: const Icon(
                          Icons.insert_chart_outlined_rounded,
                          color: Colors.white,
                          size: 28,
                        ),
                      ),
                    ],
                  ),
                ),
              );
              }),
            ),

            // ── Carte mise en avant : Mes tâches workflow ──
            SliverToBoxAdapter(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(16, 14, 16, 0),
                child: _MesTachesCard(
                  compteur: ref.watch(compteurTachesProvider).valueOrNull ?? const CompteurTaches(),
                  onTap: () async {
                    await context.push('/taches');
                    ref.invalidate(compteurTachesProvider);
                    ref.invalidate(aValiderProvider);
                  },
                ),
              ),
            ),

            // ── Section title ──
            SliverToBoxAdapter(
              child: Padding(
                padding: const EdgeInsets.fromLTRB(20, 24, 20, 12),
                child: Text(
                  'Services',
                  style: Theme.of(
                    context,
                  ).textTheme.titleSmall?.copyWith(fontWeight: FontWeight.w700),
                ),
              ),
            ),

            // ── File validation : JWT RO/RESPONSABLE ou file non vide (manager nœud) ──
            SliverToBoxAdapter(
              child: userAsync.when(
                loading: () => const SizedBox.shrink(),
                error: (_, __) => const SizedBox.shrink(),
                data: (user) {
                  final pending = ref.watch(roDemandesEnAttenteProvider).maybeWhen(
                        data: (l) => l.length,
                        orElse: () => 0,
                      );
                  final montre = (user?.peutValiderFile == true) || pending > 0;
                  if (user == null || !montre) {
                    return const SizedBox.shrink();
                  }
                  final libelle = user.jwtRoles.libelleHabilitation ??
                      (pending > 0
                          ? 'Responsable d’unité'
                          : 'Responsable opérationnel');
                  return Padding(
                    padding: const EdgeInsets.fromLTRB(16, 16, 16, 0),
                    child: _RoBanner(
                      libelle: libelle,
                      isRo: user.isRo || (!user.isChefDept && pending > 0),
                    ),
                  );
                },
              ),
            ),

            // ── Services Grid ──
            SliverPadding(
              padding: const EdgeInsets.symmetric(horizontal: 16),
              sliver: SliverGrid.count(
                crossAxisCount: 2,
                mainAxisSpacing: 12,
                crossAxisSpacing: 12,
                childAspectRatio: 1.45,
                children: [
                  _ServiceCard(
                    title: 'Notes de service',
                    subtitle: 'Actualités RH',
                    icon: Icons.campaign_rounded,
                    iconBg: AppTheme.primarySurface,
                    iconColor: AppTheme.primary,
                    onTap: () => context.push('/feed'),
                  ),
                  _ServiceCard(
                    title: 'Pointage',
                    subtitle: 'Scanner QR',
                    icon: Icons.qr_code_scanner_rounded,
                    iconBg: AppTheme.primarySurface,
                    iconColor: AppTheme.primary,
                    onTap: () => context.push('/pointage'),
                  ),
                  _ServiceCard(
                    title: 'Mes pointages',
                    subtitle: 'Temps et retards',
                    icon: Icons.history_toggle_off_rounded,
                    iconBg: AppTheme.primarySurface,
                    iconColor: AppTheme.primary,
                    onTap: () => context.push('/pointage/mes-pointages'),
                  ),
                  // Hub « À valider » : visible pour un valideur (JWT) ou dès qu'un élément attend.
                  if (userAsync.maybeWhen(data: (u) => u?.peutValiderFile == true, orElse: () => false) ||
                      (ref.watch(aValiderProvider).valueOrNull?.total ?? 0) > 0)
                    _ServiceCard(
                      title: 'À valider',
                      subtitle: 'Demandes et pointages',
                      icon: Icons.fact_check_outlined,
                      iconBg: AppTheme.warningSurface,
                      iconColor: AppTheme.warning,
                      badge: ref.watch(aValiderProvider).valueOrNull?.total ?? 0,
                      onTap: () => context.push('/a-valider'),
                    ),
                  // Mon équipe : seulement si je suis le valideur d'au moins une personne.
                  if ((ref.watch(monEquipeProvider).valueOrNull ?? const []).isNotEmpty)
                    _ServiceCard(
                      title: 'Mon équipe',
                      subtitle: 'Présence et retards',
                      icon: Icons.groups_outlined,
                      iconBg: AppTheme.successSurface,
                      iconColor: AppTheme.success,
                      onTap: () => context.push('/equipe'),
                    ),
                  _ServiceCard(
                    title: 'Mes heures sup',
                    subtitle: 'Validées et comptées',
                    icon: Icons.more_time_rounded,
                    iconBg: AppTheme.accentSurface,
                    iconColor: AppTheme.accent,
                    onTap: () => context.push('/heures-sup/moi'),
                  ),
                  if (userAsync.maybeWhen(
                    data: (u) => u?.peutDemanderHeuresSup == true,
                    orElse: () => false,
                  ))
                    _ServiceCard(
                      title: 'Demandes heures sup',
                      subtitle: 'Équipe',
                      icon: Icons.group_add_rounded,
                      iconBg: AppTheme.primarySurface,
                      iconColor: AppTheme.primary,
                      onTap: () => context.push('/heures-sup/demandes'),
                    ),
                  ...userAsync.when(
                    data: (user) {
                      if (user?.peutConfigurerPresence != true) {
                        return const <Widget>[];
                      }
                      return [
                        _ServiceCard(
                          title: 'Sites pointage',
                          subtitle: 'GPS site',
                          icon: Icons.place_rounded,
                          iconBg: const Color(0xFFECFEFF),
                          iconColor: const Color(0xFF0891B2),
                          onTap: () => context.push('/presence/sites'),
                        ),
                      ];
                    },
                    loading: () => const <Widget>[],
                    error: (_, __) => const <Widget>[],
                  ),
                  _ServiceCard(
                    title: 'Mes demandes',
                    subtitle: 'Congé, sortie, mission',
                    icon: Icons.calendar_month_rounded,
                    iconBg: AppTheme.accentSurface,
                    iconColor: AppTheme.accent,
                    onTap: () => afficherChoixDemande(context, avecListe: true),
                  ),
                  _ServiceCard(
                    title: 'Documents',
                    subtitle: 'Attestations',
                    icon: Icons.description_rounded,
                    iconBg: AppTheme.successSurface,
                    iconColor: AppTheme.success,
                    onTap: () => context.push('/documents'),
                  ),
                  _ServiceCard(
                    title: 'Formations',
                    subtitle: 'Mes demandes',
                    icon: Icons.school_rounded,
                    iconBg: AppTheme.primarySurface,
                    iconColor: AppTheme.primary,
                    onTap: () => context.push('/formations'),
                  ),
                  _ServiceCard(
                    title: 'Plaintes',
                    subtitle: 'Déclarer',
                    icon: Icons.report_problem_rounded,
                    iconBg: AppTheme.errorSurface,
                    iconColor: AppTheme.error,
                    onTap: () => context.push('/plaintes'),
                  ),
                  // SCRUM-20 : carte masquée sans évaluation non archivée ; affichée en cas d'erreur
                  // réseau pour ne pas cacher une évaluation en cours.
                  if (ref.watch(evaluationsVisiblesProvider).maybeWhen(
                        data: (visible) => visible,
                        error: (_, __) => true,
                        orElse: () => false,
                      ))
                  _ServiceCard(
                    title: 'Évaluations',
                    subtitle: 'Performance',
                    icon: Icons.star_outline_rounded,
                    iconBg: AppTheme.warningSurface,
                    iconColor: AppTheme.warning,
                    badge: ref.watch(evaluationsBadgeCountProvider).maybeWhen(
                          data: (n) => n,
                          orElse: () => 0,
                        ),
                    onTap: () => context.push('/evaluations'),
                  ),
                  _ServiceCard(
                    title: 'Organigramme',
                    subtitle: 'Hiérarchie',
                    icon: Icons.account_tree_outlined,
                    iconBg: AppTheme.successSurface,
                    iconColor: AppTheme.success,
                    onTap: () => context.push('/organigramme'),
                  ),
                  _ServiceCard(
                    title: 'Mes délégations',
                    subtitle: 'Confier mes tâches',
                    icon: Icons.swap_horiz_rounded,
                    iconBg: AppTheme.accentSurface,
                    iconColor: AppTheme.accent,
                    onTap: () => context.push('/delegations'),
                  ),
                ],
              ),
            ),

            const SliverToBoxAdapter(child: SizedBox(height: 24)),
          ],
        ),
      ),
    );
  }
}

class _ServiceCard extends StatelessWidget {
  final String title;
  final String subtitle;
  final IconData icon;
  final Color iconBg;
  final Color iconColor;
  final VoidCallback onTap;
  final int badge;

  const _ServiceCard({
    required this.title,
    required this.subtitle,
    required this.icon,
    required this.iconBg,
    required this.iconColor,
    required this.onTap,
    this.badge = 0,
  });

  @override
  Widget build(BuildContext context) {
    return Material(
      color: AppTheme.surface,
      borderRadius: BorderRadius.circular(16),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(16),
        child: Container(
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(16),
            border: Border.all(color: AppTheme.border, width: 0.5),
          ),
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: [
              Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Container(
                    width: 44,
                    height: 44,
                    decoration: BoxDecoration(
                      color: iconBg,
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Icon(icon, color: iconColor, size: 22),
                  ),
                  const Spacer(),
                  if (badge > 0)
                    Container(
                      constraints: const BoxConstraints(minWidth: 22, minHeight: 22),
                      padding: const EdgeInsets.symmetric(horizontal: 6),
                      decoration: BoxDecoration(
                        color: AppTheme.error,
                        borderRadius: BorderRadius.circular(11),
                      ),
                      alignment: Alignment.center,
                      child: Text(
                        badge > 9 ? '9+' : '$badge',
                        style: const TextStyle(
                          color: Colors.white,
                          fontSize: 11,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                    ),
                ],
              ),
              Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    title,
                    style: Theme.of(context).textTheme.labelMedium?.copyWith(
                      fontWeight: FontWeight.w600,
                      color: AppTheme.textPrimary,
                    ),
                  ),
                  Text(
                    subtitle,
                    style: Theme.of(
                      context,
                    ).textTheme.bodySmall?.copyWith(fontSize: 11),
                  ),
                ],
              ),
            ],
          ),
        ),
      ),
    );
  }
}

// ── RO Banner ────────────────────────────────────────────────────────────────

class _RoBanner extends StatelessWidget {
  final String libelle;
  final bool isRo;
  const _RoBanner({required this.libelle, required this.isRo});

  @override
  Widget build(BuildContext context) {
    final color = isRo ? const Color(0xFF0D9488) : AppTheme.primary;

    return InkWell(
      onTap: () => GoRouter.of(context).push('/demandes-admin/ro/validation'),
      borderRadius: BorderRadius.circular(14),
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
        decoration: BoxDecoration(
          gradient: LinearGradient(
            colors: [color.withValues(alpha: 0.08), color.withValues(alpha: 0.04)],
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
          ),
          borderRadius: BorderRadius.circular(14),
          border: Border.all(color: color.withValues(alpha: 0.25)),
        ),
        child: Row(
          children: [
            Container(
              padding: const EdgeInsets.all(10),
              decoration: BoxDecoration(
                color: color.withValues(alpha: 0.12),
                borderRadius: BorderRadius.circular(12),
              ),
              child: Icon(Icons.how_to_reg_rounded, color: color, size: 20),
            ),
            const SizedBox(width: 14),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    'File de validation',
                    style: TextStyle(
                      fontWeight: FontWeight.bold,
                      fontSize: 14,
                      color: color,
                    ),
                  ),
                  const SizedBox(height: 2),
                  Text(
                    '$libelle — demandes de votre nœud à valider',
                    style: const TextStyle(
                      fontSize: 12,
                      color: AppTheme.textTertiary,
                    ),
                  ),
                ],
              ),
            ),
            Icon(Icons.chevron_right_rounded, color: color, size: 20),
          ],
        ),
      ),
    );
  }
}

/// Encart « Ce mois-ci » de l'accueil, calculé depuis les demandes M01 du collaborateur (SCRUM-21).
class _ResumeMois {
  const _ResumeMois(this.titre, this.detail);

  final String titre;
  final String detail;

  static _ResumeMois depuis(List<DemandeAdminItem> demandes) {
    final now = DateTime.now();
    final debutMois = DateTime(now.year, now.month, 1);
    final finMois = DateTime(now.year, now.month + 1, 0);
    bool couvreLeMois(DemandeAdminItem d) {
      final debut = DateTime.tryParse(d.periodeDebut ?? '');
      final fin = DateTime.tryParse(d.periodeFin ?? d.periodeDebut ?? '');
      return debut != null && fin != null && !debut.isAfter(finMois) && !fin.isBefore(debutMois);
    }

    final absences = demandes
        .where((d) => d.statut == 'APPROUVEE' && d.typeDemande != 'ORDRE_MISSION' && couvreLeMois(d))
        .length;
    final enCours = demandes
        .where((d) =>
            d.statut == 'EN_VALIDATION_SUPERIEUR' ||
            d.statut == 'EN_VALIDATION_RRH' ||
            d.statut == 'SOUMISE' ||
            d.statut == 'EN_COURS' ||
            d.statut == 'A_COMPLETER')
        .length;
    return _ResumeMois(
      absences == 0 ? 'Aucune absence approuvée' : '$absences absence${absences > 1 ? 's' : ''} approuvée${absences > 1 ? 's' : ''}',
      enCours == 0 ? 'Aucune demande en attente' : '$enCours demande${enCours > 1 ? 's' : ''} en cours de validation',
    );
  }
}

class _MesTachesCard extends StatelessWidget {
  const _MesTachesCard({required this.compteur, required this.onTap});

  final CompteurTaches compteur;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final aTraiter = compteur.aTraiter;
    final enRetard = compteur.enRetard;

    return Material(
      color: AppTheme.surface,
      borderRadius: BorderRadius.circular(16),
      child: InkWell(
        key: const Key('home-mes-taches-card'),
        onTap: onTap,
        borderRadius: BorderRadius.circular(16),
        child: Container(
          padding: const EdgeInsets.all(16),
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(16),
            border: Border.all(
              color: enRetard > 0
                  ? AppTheme.error.withValues(alpha: 0.45)
                  : AppTheme.primary.withValues(alpha: 0.25),
            ),
          ),
          child: Row(
            children: [
              Container(
                padding: const EdgeInsets.all(10),
                decoration: BoxDecoration(
                  color: AppTheme.primarySurface,
                  borderRadius: BorderRadius.circular(12),
                ),
                child: const Icon(
                  Icons.assignment_turned_in_rounded,
                  color: AppTheme.primaryDark,
                  size: 24,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        const Flexible(
                          child: Text(
                            'Mes tâches',
                            style: TextStyle(
                              fontWeight: FontWeight.w700,
                              fontSize: 15,
                              color: AppTheme.textPrimary,
                            ),
                          ),
                        ),
                        const SizedBox(width: 8),
                        Container(
                          padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 2),
                          decoration: BoxDecoration(
                            color: aTraiter > 0 ? AppTheme.primary : AppTheme.surfaceMuted,
                            borderRadius: BorderRadius.circular(999),
                          ),
                          child: Text(
                            '$aTraiter',
                            style: TextStyle(
                              fontSize: 12,
                              fontWeight: FontWeight.w700,
                              color: aTraiter > 0 ? Colors.white : AppTheme.textSecondary,
                            ),
                          ),
                        ),
                        if (enRetard > 0) ...[
                          const SizedBox(width: 6),
                          Container(
                            padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 2),
                            decoration: BoxDecoration(
                              color: AppTheme.errorSurface,
                              borderRadius: BorderRadius.circular(999),
                            ),
                            child: Text(
                              '$enRetard en retard',
                              style: const TextStyle(
                                fontSize: 11,
                                fontWeight: FontWeight.w700,
                                color: AppTheme.errorDark,
                              ),
                            ),
                          ),
                        ],
                      ],
                    ),
                    const SizedBox(height: 3),
                    Text(
                      aTraiter == 0
                          ? 'Aucune tâche à traiter pour le moment'
                          : '$aTraiter tâche${aTraiter > 1 ? 's' : ''} en attente d’action',
                      style: const TextStyle(
                        fontSize: 12,
                        color: AppTheme.textSecondary,
                      ),
                    ),
                  ],
                ),
              ),
              const Icon(Icons.chevron_right_rounded, color: AppTheme.textTertiary),
            ],
          ),
        ),
      ),
    );
  }
}
