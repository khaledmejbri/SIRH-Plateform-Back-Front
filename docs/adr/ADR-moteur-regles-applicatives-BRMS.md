# ADR — Moteur de Règles Applicatives Unifié (BRMS / Policy Engine)

- **Statut** : Accepté le 28/12/2026 (branche `UAT2`, décision fonctionnelle **D-P44**)
- **Co-auteurs** : Architecte Principal (`Carbon High`) & Orchestrateur SIRH
- **Services concernés** : `svc-workflow` (PDP), `svc-presence` (PEP), `svc-referentiel-rh` (PEP Lot R2), `rh-admin-web` (Rule Studio), `rh_mobile_app` (Lot R2)

## 1. Contexte et décision architecturale : Rule AST (PDP / PEP) vs Fonctions SQL (`PL/pgSQL`)

**Décision** : Les règles métier dynamiques paramétrées par la RH ne sont **jamais** compilées en fonctions SQL (`PL/pgSQL`) ni évaluées par un moteur de script libre. Elles reposent sur un **AST déclaratif JSON non-Turing-complet** évalué en mémoire par `svc-workflow` (**PDP** — *Policy Decision Point*) et appliqué par chaque microservice propriétaire (**PEP** — *Policy Enforcement Point*).

**Motifs** :
1. **Sécurité & isolation multi-société** : aucun privilège DDL (`CREATE FUNCTION`), zéro SQLi, respect strict du filtre Hibernate `@TenantId` et de `SocieteContexte`.
2. **Isolation microservices (1 base par service)** : une règle RH combine des variables issues de plusieurs bases (`referentiel_rh_db`, `presence_db`, `workflow_db`).
3. **Effets hors SQL** : formules Excel Apache POI (`=COUNTIF(...)+COUNTIF(...,"JF")`), notifications Kafka `rh.notifications`, adaptation UX web & mobile Flutter.
4. **Simulation instantanée & gouvernance** : évaluation pure en Java (`~5 µs` / contexte, zéro écriture DB), trace explicative complète, versioning `BROUILLON / PUBLIEE / RETIREE`, contrôle 4 yeux (`D-W3-06`), journal légal 5 ans (`C-L-02`) et bascule instantanée `MOTEUR ↔ HERITE`.
5. **SQL paramétré côté PEP** : SQL reste utilisé uniquement via des requêtes statiques compilées et indexées dont les paramètres (seuils, mode FIFO, délai de carence) sont pilotés par la décision du PDP.

## 2. Socle data-driven & Invalidation temps réel

- **`CatalogueReglesMetier`** (`svc-workflow`) : registre déclaratif des domaines de règles (`NatureTypeObjet.REGLES_METIER`), leurs variables, leurs actions typées (`BOOLEEN`, `ENTIER`, `DECIMAL`, `TEXTE`, `LISTE`, `MULTI_LISTE` avec `groupe`, `min`, `max`, `pas`, `max_longueur`, `libelles_valeurs`, `source_valeurs`, `defaut`) et leurs presets prêts à l'emploi (`presets_regles_metier`).
- **Cache multi-niveaux + Kafka** :
  - Cache Caffeine `wf-regles-publiees` dans `svc-workflow` indexé par `(societeId, objetType)` (TTL 60 s), invalidé à chaque publication/activation/bascule.
  - Émission après commit sur le topic Kafka **`rh.workflow.regles.modifiees`** (JSON texte via `KafkaTemplate<String, String>` : `{ "evenement_id", "societe_id", "objet_type", "mode", "version_numero", "horodatage" }`).
  - Caches Caffeine locaux (TTL 30 s) dans `svc-presence` (et `svc-referentiel-rh` en Lot R2) invalidés immédiatement (`< 50 ms`) par `@KafkaListener`.
  - **Invariants non négociables** : 0 appel HTTP dans `@Transactional`, 0 bean `@LoadBalanced`, repli silencieux sur `Politique*.STANDARD` en mode `HERITE` ou panne réseau.

## 3. Rétro-compatibilité `POINTAGE` (D-P27 → D-P44)

Les versions `POINTAGE` déjà en base avec `notifications_dynamiques` restent 100 % valides :
- `DefinitionValidateur` supporte le dual-schema sur `POINTAGE` (`regles_metier` OU `notifications_dynamiques` legacy).
- `PointageDefinitionAdaptateur` convertit à la volée tout modèle legacy `notifications_dynamiques` en `ReglesMetierDefinition` canonique à l'évaluation, et maintient la rétro-compatibilité de `GET /internal/workflow/v1/pointage/regle-active`.
- Côté web, un brouillon legacy est converti de façon transparente vers `PanneauReglesMetier`.

## 4. Arbitrages fonctionnels validés (Q1–Q4)

- **Q1 (Jour férié sur repos hebdomadaire)** : un jour férié tombant un jour non ouvré du régime (ex. dimanche) reste `"RH"` et n'est ni qualifié `"JF"` ni ajouté à `JOUR TRAVAILLE`.
- **Q2 (`POINTAGE_UNIQUE_PRESENCE`)** : dès la 1ʳᵉ entrée valide, la journée est `COMPLET` et créditée de la durée de l'horaire du jour (ou `heures_jour_reference` du régime), surchargeable par `duree_journee_forfaitaire_heures`.
- **Q3 (Découvert de solde congés — Lot R2)** : plafond de découvert figé sur la demande à la soumission (`_solde_min_autorise`).
- **Q4 (Coexistence avec `Paramètres`)** : héritage par défaut des réglages `Paramètres`, surcharge explicite dès qu'une règle active en mode `MOTEUR` renseigne une action.

## 5. Découpage par lots

- **Lot R1 (en cours)** : Socle BRMS data-driven + Cache/Kafka `rh.workflow.regles.modifiees` + `TEMPS_TRAVAIL` enrichi (`21 + 1 JF = 22`, arrondi, plafond) + `POINTAGE` complet (pauses, 3 modes de journée, pause auto, grâce retard, notifs RO/RH, API mobile `politique-effective`) + **Rule Studio web** (2 vues, `GrapheCircuitWorkflow` SVG, `PanneauReglesMetier` & `PanneauSimulationRegles` data-driven).
- **Lot R2** : `REGLES_DOCUMENTS` (FIFO strict / dérogation / libre, doublons, carence, SLA), `REGLES_CONGES` (préavis, rétroactif, PJ, durée max, découvert figé) et adaptation dynamique mobile Flutter 3.29.2.
- **Lot R3** : Dry-Run sur population réelle, `REGLES_FORMATIONS` / `REGLES_EVALUATIONS`, Import/Export JSON de packs de règles.

