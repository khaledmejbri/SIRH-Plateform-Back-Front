# Base fonctionnelle — SIRH RH-Évènement

| | |
|---|---|
| **Produit** | Plateforme SIRH *RH-Évènement* (v2) |
| **Client cible** | AGUA — Service d’assainissement |
| **Canaux** | Application mobile *RH Connect* (Flutter) · Portail d’administration *Plateforme RH* (React) |
| **Langue métier** | Français |
| **Cadre légal de référence** | Tunisie (CNSS, conservation des pièces, RGPD / protection des données) |
| **Statut du document** | Base fonctionnelle consolidée à partir du CDC v2 et du code existant |
| **Date** | 12 août 2026 |

Ce document décrit **à quoi sert l’application**, **tous les modules fonctionnels**, **les règles métier** et **les contraintes**.  
Quand le produit livré diverge du CDC, l’écart est indiqué explicitement (`Livré` / `Partiel` / `Cible`).

---

## 1. À quoi sert cette application

Le SIRH digitalise les processus RH d’une organisation de service public / semi-public (assainissement) pour que :

1. **Le collaborateur** gère depuis son téléphone : congés, autorisations de sortie, missions, documents, formations, plaintes, évaluations, organigramme, pointage.
2. **Le responsable opérationnel (RO)** valide les demandes de son unité, déclare les plaintes externes, suit son équipe.
3. **La RH (RRH)** administre le référentiel, traite les files d’attente, pilote les campagnes d’évaluation, le plan de formation et le suivi des plaintes.
4. **La direction** dispose d’une vue consolidée (effectifs, demandes, alertes) — cible CDC.

**Problème métier résolu** : aujourd’hui les processus RH sont papier / e-mail / Excel, lents, peu traçables, et inadaptés au terrain (équipes mobiles, sites multiples). L’application vise à :

- réduire les délais de traitement des demandes RH (objectif CDC : **−80 %**) ;
- garantir une **traçabilité** de chaque décision (qui a validé, quand, avec quel motif) ;
- offrir une expérience **mobile-first** pour les agents de terrain ;
- préparer l’intégration future d’une **paie** (soldes de congés, bulletins) sans la porter dans le SIRH aujourd’hui.

**Ce que l’application n’est pas** : un logiciel de paie, un ERP financier, un GED documentaire complet, ni un ATS de recrutement mature. Ces sujets sont hors périmètre immédiat ou en cible (voir § 10).

---

## 2. Objectifs stratégiques

| Objectif | Indicateur / cible CDC |
|---|---|
| Automatiser les workflows RH (demande → RO → RRH) | Délai de traitement −80 % |
| Expérience mobile moderne, y compris hors ligne | File locale + synchro automatique |
| Aide à la décision (évaluations, files SLA, alertes) | Codage couleur, KPI, files d’attente |
| Traçabilité complète | Journal d’actions immuable, conservation **5 ans** (audit) / **10 ans** (pièces, droit tunisien) |
| Conformité | RGPD, consentement biométrique, droit à l’oubli |
| Disponibilité | SLA **99,5 %** |
| Intégration paie | Préparée, **non livrée** |

---

## 3. Périmètre produit

### 3.1 Canaux

| Canal | Public | Rôle |
|---|---|---|
| **RH Connect** (Flutter, iOS / Android) | Collaborateur, RO, chef de département | Saisie, suivi, validation de premier niveau, pointage, organigramme |
| **Plateforme RH** (React, back-office) | RH, Direction, Admin | Référentiel, files d’attente, campagnes, organigramme éditable, tableaux de bord |
| **API Gateway** (point d’entrée unique) | Tous les clients | Authentification JWT, routage, CORS |

Tous les appels clients passent par la gateway (`/api/**`). Les microservices internes ne sont pas exposés directement.

### 3.2 Modules fonctionnels (carte)

| Code | Module | Canal principal | État |
|---|---|---|---|
| **M00** | Référentiel RH, structure, organigramme, comptes | Web + Mobile (lecture) | **Livré** |
| **AUTH** | Identité, rôles, provisionnement de comptes | Tous | **Livré** |
| **NOTIF** | Notifications temps réel (WebSocket) + e-mail | Tous | **Livré** |
| **M01** | Demandes administratives (congé, sortie, mission) | Mobile + Web RH | **Livré** ; solde de congé annuel **Cible** (§ 6.6, D-S01 à D-S14, besoin du 12/11/2026) ; import des collaborateurs M00 **Cible** (§ 5.5, D-I01 à D-I12) ; champs de l’import paramétrables **Cible** (§ 5.5, D-I14 à D-I26, besoin du 13/11/2026) ; champs personnalisés de la fiche et des ajustements de solde **Cible** (§ 5.5 ter, D-I27 à D-I41, besoin du 13/11/2026) |
| **M02** | Documents administratifs (attestations, bulletins…) | Mobile + Web RH | **Livré** |
| **M03** | Notes de service / actualités + accusé de lecture | Mobile | **Cible** (le fil fictif du mobile est retiré, D-T02.a, recette UAT du 06/11/2026) |
| **M04** | Plaintes internes / externes | Mobile + Web RH | **Livré** (transcription vocale : champ prévu, moteur IA non branché) |
| **M05** | Besoins / demandes de formation + plan annuel | Mobile + Web RH | **Livré** (évaluations à chaud/froid : **cible**) |
| **M06** | Besoins en personnel | — | **Cible** |
| **M07** | Évaluations (semestrielles / annuelles, templates, scoring) | Mobile + Web RH | **Livré** (vague améliorations : matching profil métier, notif/rubrique, UX — voir `docs/sirh_evaluations_vague.md`) |
| **M08** | EPI (catalogue, stock, attributions) | — | **Cible** |
| **M09** | Pointage digital (QR + GPS + vérification faciale) | Mobile + Web RH | **Livré (Must QR+géofence)** ; vérification faciale **Livrée, réglage INACTIVE par défaut** (D-P06 à D-P10, § 14.2 bis) ; horaires par site + heures supplémentaires **Livrés le 02/11/2026** (D-P11 à D-P16, § 14.2 ter, décisions du 02/11/2026) ; temps de travail par collaborateur **Livré le 06/11/2026** (D-P17, § 14.2 quater, besoin du 05/11/2026) ; TOTP = Cible |
| **M10** | Recrutement / ATS + matching CV | — | **Cible** |
| **M11** | Chatbot RH (RAG) | — | **Cible** |
| **M12** | Tableaux de bord & analytics | Web | **Partiel** (compteurs d’accueil) |
| **WF** | Moteur de workflow paramétrable par société et passage au multi-société (D-W01 à D-W30, D-SOC01 à D-SOC14 ; spec `docs/specs/SPEC-moteur-workflow.md`, ADR `docs/adr/ADR-moteur-workflow.md`, besoin client du 17/11/2026) | Web + Mobile | **Cible** (lots W0 à W9) |

### 3.3 Lisibilité des écrans (D-L01, D-L02 — recette UAT du 06/11/2026, lot 1, fiche `docs/jira/fiche_lot1_uat.md`, **Cible**, choix par défaut à confirmer client)

Demande du client acheteur (06/11/2026) : « aucun UUID à l’écran, chaque information présente et claire ».

- **D-L01.a — Aucun identifiant technique affiché** (web, mobile, CSV, notifications, PDF) : ni UUID complet ou tronqué, ni « Réf. » hexadécimale, ni identifiant en millisecondes. Personne : « Prénom Nom (matricule) » en tableau, « Prénom Nom » en phrase ; unité, site, campagne, template : libellé ; demande : numéro lisible (D-L02). Référence introuvable : « Collaborateur introuvable » (etc.), jamais l’identifiant. Toute réponse d’API destinée à un écran porte les noms et libellés des objets qu’elle référence, résolus par le serveur (l’écran ne dépend jamais d’un nom absent).
- **D-L01.b — Aucun code brut** : tout code d’énumération est traduit en libellé français accentué, un seul libellé par code ; code inconnu → « Valeur non reconnue » (jamais un statut par défaut). Une table de libellés unique par canal (web, mobile), ou le libellé fourni par l’API ; remplacée par le paramétrage (§ 3.5). Les commentaires d’historique rédigés par le serveur ne contiennent aucun code ; les commentaires déjà stockés ne sont pas réécrits.
- **D-L01.c — Formats français** : `jj/mm/aaaa`, `jj/mm/aaaa hh:mm` (secondes seulement selon D-P18.c), période « du … au … (n jours) », « 06/11/2026 (1 jour) », virgule décimale, « 17 % », durées `hh:mm` ou « 2 h 30 », heure Africa/Tunis, sélecteurs de date et d’heure en français (lundi en premier). Exports CSV : mêmes dates et libellés (séparateur et encodage inchangés).
- **D-L01.d — Accents et orthographe** corrects partout, recommandations et notifications comprises ; aucune abréviation tronquée.
- **D-L01.e — Vocabulaire unique** (glossaire § 24) : « RH » (pas « RRH ») ; « responsable » (pas « RO ») ; « collaborateur » (pas « travailleur ») ; « questionnaire technique par défaut » (pas « fallback ») ; « ordre d’arrivée » (pas « FIFO ») ; « entrées / sorties » (pas « paires ») ; « tentatives de pointage » (pas « essais ») ; « emplacement enregistré » (pas « posé ») ; « journées » ; « Système (automatique) » pour un acteur automatique. Aucune référence interne de ce document (`C-L-07`, `D-P04`…) à l’écran.
- **D-L01.f — Pas de valeur factice** : aucun « 0/5 », « 0/20 · Insuffisant », « 0 % » pour une donnée absente (D-E14 étendue au mobile et aux listes).
- **D-L01.g — Tout bouton a un nom** (libellé accessible, info-bulle) ; boutons de création flottants avec leur texte.
- **D-L01.h — Titres et menus** : titre d’onglet du navigateur propre à chaque page, sous-titres de menu sans jargon, icônes distinctes.
- **D-L03 — Confirmation avant toute action à effet** (décision de l’utilisateur du 06/11/2026, question Q4 de la fiche lot 1 ; contrainte C-UX-04 ; **tranché**) :
  - a. **Actions concernées** (web et mobile, tous rôles) : toute action qui change le statut d’un objet, le retire ou le supprime : archiver, clôturer / clore, terminer, désactiver, supprimer, valider / approuver, refuser, annuler (une demande, une campagne, une demande d’heures sup), révoquer, régénérer un QR, débloquer un ré-enrôlement, prendre en charge (document, alerte). **Non concernées** : enregistrer un formulaire de création ou de modification (le bouton « Enregistrer » suffit), filtres, navigation, export CSV, marquer une notification comme lue (D-NOT01), le pointage lui-même (parcours propre M09).
  - b. **Fenêtre** : titre « Êtes-vous sûr ? » ; message qui nomme l’action **et l’élément** par son nom ou son numéro lisible (D-L01.a, D-L02) : « Archiver Sarra Khemiri (COL-WEB) ? », « Refuser la demande DEM-202611-0003 de Sarra Khemiri ? », « Terminer la campagne Évaluation T4 2026 ? » ; conséquence en une phrase quand l’action est irréversible (« Cette action est définitive. ») ; deux boutons : « Annuler » (focus par défaut, touche Échap, toucher hors fenêtre) et le **verbe de l’action** (« Archiver », « Refuser »… jamais « OK » ni « Oui »).
  - c. « Annuler » ferme la fenêtre **sans aucun appel au serveur** ; l’objet est inchangé.
  - d. Une action qui exige un motif ou une conclusion (refus M01 C-M01-03, refus de pointage manuel, clôture d’alerte D-E08, dérogation FIFO, déblocage D-P07.e) porte ce champ **dans la même fenêtre** ; le bouton d’action reste inactif tant que le champ obligatoire est vide.
  - e. Après confirmation, le bouton d’action est inactif pendant l’appel (pas de double envoi) ; succès → message de réussite et fenêtre fermée ; erreur (403, 409, 422) → message en clair dans la fenêtre, objet inchangé.
  - f. Les confirmations natives du navigateur (`window.confirm`) sont remplacées par cette fenêtre ; même composant partout sur chaque canal (web, mobile). Le serveur n’est pas modifié : ses contrôles (droits, statut) restent la garde.
  - g. DIRECTION n’a aucun bouton d’action, donc aucune fenêtre de confirmation.
- **D-L02 — Numéro lisible** attribué à la création, unique, immuable : `DEM-AAAAMM-NNNN` (demande M01), `DOC-` (document), `FOR-` (formation), `HS-` (heures sup), `PM-` (pointage manuel), sur le modèle des plaintes `PLT-AAAAMM-NNNN` ; `NNNN` = rang dans le mois de création (Africa/Tunis), 4 chiffres (5 au-delà de 9999) ; objets existants numérotés par date de création ; recherche par numéro dans les listes.

### 3.4 Navigation et fiches de détail (D-N01, D-N02 — recette UAT du 06/11/2026, lot 2, fiche `docs/jira/fiche_lot2_uat.md`, **Cible**, choix par défaut à confirmer client)

Demande du client acheteur (06/11/2026) : « je clique sur le nom d’un collaborateur et j’ai toutes ses informations, retards, hiérarchie, pointages… ; pas que la fiche collaborateur, le détail de toutes les choses ».

- **D-N01 — Plateforme RH.** Toute entité a une page de détail avec une URL propre (rechargeable, partageable, retour arrière) : collaborateur (fiche 360° : identité, hiérarchie et valideur D-H03, collaborateurs encadrés, présence — pointages, temps de travail, retards D-P19, pointages manuels, heures sup —, demandes, documents, formations, plaintes, évaluations et alertes d’écart, compte), unité, site, campagne, évaluation, demande M01, document, plainte, formation, demande d’heures sup, pointage manuel, alerte d’écart (existante). Tout nom affiché est un lien vers sa fiche (sauf exports). Fil d’Ariane, retour à la liste avec ses filtres, objets liés avec lien vers la liste filtrée, états vide / erreur / chargement. Droits **inchangés** : une fiche montre ce que le rôle lit déjà (§ 4.2) ; DIRECTION lit toutes les fiches sans action. **D-N01.a (décision de l’utilisateur du 06/11/2026, constat DG-2, tranché ; remplace le choix par défaut « plaintes comprises »)** : DIRECTION voit **toute** la fiche 360° d’un collaborateur (identité, courriel professionnel, hiérarchie, présence, demandes, documents, formations, évaluations et alertes d’écart, compte) **sauf les plaintes**, réservées aux RH et ADMIN pour confidentialité. **Q13 tranchée par l’utilisateur le 06/11/2026 : la réserve vaut partout**, pas seulement dans la fiche 360° : pour DIRECTION, pas d’entrée de menu « Plaintes », pas de liste, pas de fiche plainte ni de suivi, pas d’onglet, de compteur ou de lien « Plaintes » (fiche 360°, accueil, objets liés), aucun `PLT-` dans la recherche globale, aucune notification de plainte ; côté serveur, liste (avec ou sans `collaborateurId`), détail et suivi d’une plainte → **403** pour un appelant dont le seul rôle back-office est DIRECTION (expression `PLAINTES_LECTURE` = RH, ADMIN, ADR `docs/adr/ADR-UAT-lot2-fiches-detail.md`). Exception inchangée : un membre de la DIRECTION auteur d’une plainte (ou responsable valideur d’une plainte externe, C-M04-01) suit la sienne depuis le mobile comme tout collaborateur. **ADMIN garde l’accès aux plaintes** (choix par défaut de l’architecte, à confirmer : « réservées aux RH » pourrait exclure ADMIN). Identifiant inexistant → page « Introuvable » ; interdit → « Accès refusé » ; jamais de redirection silencieuse. Recherche globale (personne, unité, site, numéro) dans l’en-tête. L’écran « Unités (référentiel) » est fusionné dans l’organigramme et la fiche unité.
- **D-N02 — RH Connect.** « Mon dossier » (identité, hiérarchie, valideur, raccourcis vers ses objets) ; « Mes pointages » (31 derniers jours : pointages, motif de refus en clair, temps du jour, retard, état, accès au pointage manuel) ; fiche **annuaire** de tout collègue depuis l’organigramme (nom, poste, intitulé de rôle, unité, responsable, courriel professionnel — rien d’autre) ; fiche **d’équipe** pour le valideur D-H03 du collaborateur (manager du nœud, ou premier ancêtre managé), quel que soit son profil : annuaire + présence des 31 derniers jours (pointages, temps, retards, pointages manuels, heures sup comptées) + demandes M01 dont il est ou a été le valideur ; **pas** d’évaluation, de document, de plainte ni de formation ; hors périmètre → 403 (identité lue dans le JWT). Hub « À valider » du responsable (demandes M01 + pointages manuels + ses demandes d’heures sup en attente RH). Notifications ouvrant le détail de l’objet (type et identifiant portés en champs structurés). Révise D-P17.k pour la vue mobile (présence du collaborateur et de l’équipe du responsable, désormais au lot 2).
- **D-N01.b — Modale de détail puis page complète (décision de l’utilisateur du 07/11/2026, tranché ; complète D-N01, contrainte C-UX-05).** Retour client : « dans chaque tableau, je peux entrer dans les détails, par exemple collaborateur : son CV, ses demandes, ses pointages, ses heures et tout, en cliquant sur le nom du collaborateur ou la référence, et une modale s’affiche ; pas que collaborateur ». Règle :
  - a. **Déclencheur** : dans **tous** les tableaux de la Plateforme RH, un clic sur un nom de collaborateur ou sur une référence lisible (`DEM-`, `DOC-`, `FOR-`, `HS-`, `PM-`, `PLT-` pour RH et ADMIN seulement, D-L02) ouvre une **grande modale à onglets** sur la page en cours (la liste reste derrière, filtres conservés). Objets concernés : collaborateur, demande administrative, document, formation, demande d’heures sup, pointage manuel, site de pointage, unité, campagne, évaluation, alerte d’écart, plainte (RH et ADMIN). Le nom ou la référence reste un vrai lien vers la page complète : Ctrl + clic, clic molette ou « Ouvrir dans un nouvel onglet » ouvrent la page complète.
  - b. **Page complète** : la modale porte un bouton « Ouvrir la fiche complète » qui mène à la page de détail D-N01 (URL propre, partageable, rechargeable). La page complète garde son contenu (fiche `docs/jira/fiche_lot2_uat.md` § 2).
  - c. **Onglets de la modale collaborateur**, dans cet ordre : Profil (nom, matricule, poste, intitulé de rôle D-H06, famille · niveau en libellés, unité avec son chemin, supérieur) ; CV / documents (**source non tranchée**, voir § 23 Q14) ; Demandes administratives ; Documents (demandes de documents M02) ; Évaluations (et alertes d’écart pour RH, ADMIN, DIRECTION) ; Pointages (31 derniers jours, pointages manuels compris) ; Temps de travail et heures sup (temps par jour, retards D-P19, heures sup comptées) ; Formations (demandées ou ciblées ; ordre Évaluations / Formations inversé par l’utilisateur le 09/11/2026) ; Plaintes (**RH et ADMIN seulement, jamais DIRECTION**, D-N01.a) ; Hiérarchie (chemin, responsable direct, valideur D-H03, collaborateurs encadrés). Autres objets : contenu de leur page de détail, regroupé en onglets (au minimum « Détail » et « Historique » quand l’objet a un historique).
  - d. **Liens croisés** : un nom ou une référence affiché dans la modale ouvre la modale de cet objet **dans la même fenêtre** ; un bouton « Retour » revient à l’objet précédent (onglet compris) ; la fermeture ferme toute la pile.
  - e. **Clavier et accessibilité** : Échap ferme la modale ; le focus est piégé dans la modale tant qu’elle est ouverte ; à l’ouverture il va sur le titre (nom de l’objet) ; à la fermeture il revient sur l’élément cliqué ; onglets navigables au clavier ; clic sur le fond = fermeture.
  - f. **États par onglet** : chargement (squelette), vide (message explicite, ex. « Aucun pointage sur la période »), erreur réseau (« Réessayer »), 403 (« Vous n’avez pas accès à cette information », sans « Réessayer ») ; l’échec d’un onglet ne bloque pas les autres. Objet inexistant → « Élément introuvable » dans la modale.
  - g. **Droits** : ceux de D-N01 et § 4.2, inchangés. DIRECTION : modale en lecture, onglet Plaintes absent. Aucun identifiant technique (UUID) affiché (D-L01).
  - h. **Choix par défaut (CPD, à confirmer)** : la modale est une consultation, **sans bouton d’action** (Approuver, Refuser, Clore… restent sur la liste et la page complète) ; ouvrir la modale n’ajoute pas d’entrée à l’historique du navigateur ; largeur ≥ 80 % de l’écran à partir de 1024 px, plein écran sous 768 px. Ne s’applique pas à RH Connect (écrans de détail plein écran, D-N02).
- **D-N03 — Menu de la Plateforme RH par ordre d’usage, avec sous-menus (décision de l’utilisateur du 07/11/2026, tranché ; contrainte C-UX-06).** Retour client : « le menu doit être selon l’utilisation : Pointage en deuxième au lieu de Plaintes, avec sous-menu…, puis collaborateurs, formations… ». Ordre exact :
  1. Accueil
  2. **Pointage** ▸ Pointages · Temps de travail · Heures supplémentaires · Pointages manuels · Sites et bornes
  3. **Collaborateurs** ▸ Fiches collaborateurs · Organigramme
  4. Demandes administratives
  5. Documents administratifs
  6. **Paramétrage** ▸ Structure RH · Organisation · Paramètres (Paramètres au lot 3, D-R10)
  7. Formations
  8. Évaluations
  9. Plaintes (RH et ADMIN seulement, D-N01.a)
  - Ordre révisé par l’utilisateur le 09/11/2026 : demandes avant formations, Paramétrage juste après les demandes.
  - a. Les sous-entrées de Pointage pointent vers les onglets existants de l’écran des sites de pointage (onglet porté par l’URL) et vers l’écran Heures supplémentaires ; les adresses existantes restent valides. L’onglet « Vérification faciale » n’a pas d’entrée de menu propre (reste un onglet de l’écran, voir § 23 Q16).
  - b. Un groupe (▸) se déplie et se replie au clic sans changer de page ; le groupe qui contient la page affichée est déplié à l’ouverture ; l’entrée active (sous-entrée et son groupe) est surlignée, y compris sur une page de détail (ex. fiche collaborateur → « Fiches collaborateurs ») ; le titre de la page reprend le libellé de l’entrée.
  - c. Sous 768 px : menu dans un tiroir ouvert par un bouton nommé « Ouvrir le menu », mêmes groupes ; choisir une page ferme le tiroir ; Échap le ferme.
  - d. Rôles : DIRECTION sans Plaintes et sans écriture ; au lot 2, le groupe Paramétrage reste masqué pour DIRECTION (Structure RH et Organisation sont aujourd’hui réservées à l’écriture) ; au lot 3, DIRECTION voit Paramètres en lecture seule (D-R02.i). Un groupe sans aucune entrée visible n’est pas affiché.

### 3.5 Paramétrage (D-R01 à D-R10 — recette UAT du 06/11/2026, lot 3, fiche `docs/jira/fiche_lot3_uat.md`, **Cible**, choix par défaut à confirmer client)

Demande du client acheteur (06/11/2026) : « tout doit être paramétrable (écran de paramètres dans l’application web) : alertes RH (créer, modifier, supprimer), statuts, types de réponse… pas de listes figées dans le code ». Seules les familles métier sont aujourd’hui une table administrable (sans écran).

- **D-R01 — Principe : on paramètre les données, pas le comportement.** Liste de **valeurs métier** (familles métier, niveaux de séniorité, niveaux d’alerte d’écart, conclusions de clôture d’alerte, types de document, types de congé) : création, modification, désactivation, suppression si jamais utilisée. **Codes de comportement** (statuts et transitions de tous les workflows, motifs de refus de pointage, types de demande M01, types de plainte, types de question, échelle des 5 étoiles, appréciations du score, profils d’accès) : libellé, description, couleur, ordre ; activation seulement pour les types de question (sauf « Note 1 à 5 ») ; ni création ni suppression (une transition est une règle contrôlée par le serveur). Restent figées, règles du client à rouvrir avec lui : tolérances 0–90 min par 15 (D-P11), ouvertures d’heures sup 30 min–4 h par 30 (D-P13), sortie ≤ 2 h (C-M01-01), 31 jours (D-P17.g), rayon 5–100 m (D-P01 / D-P37).
- **D-R02 — Règles communes.** Code généré depuis le libellé, unique, immuable, montré seulement dans Paramètres ; libellé 2–80 caractères, unique sans casse ni accents ; couleur dans une palette fixe de 8 couleurs contrastées ; changement de libellé effectif partout pour l’avenir, historiques affichés avec le libellé courant, rien n’est réécrit ; désactivation = plus proposé à la saisie, existant conservé, encore proposé dans les filtres s’il est utilisé ; suppression seulement si jamais utilisé et non système, sinon 409 `PARAMETRE_UTILISE` (nombre d’utilisations) ou 409 `PARAMETRE_SYSTEME` ; ordre choisi par la RH ; journal (auteur JWT, date, avant / après, 5 ans, C-L-02) ; version optimiste (409 `PARAMETRE_MODIFIE_ENTRE_TEMPS`) ; RH et ADMIN écrivent, DIRECTION lit, collaborateur et responsable lisent les valeurs actives utiles à la saisie ; prise en compte en moins d’une minute ; valeurs initiales = valeurs actuelles du code, mêmes codes. **D-R02.i tranché par l’utilisateur le 06/11/2026 (ADM-1)** : dans Paramètres, RH et ADMIN ont exactement les mêmes droits d’écriture (aucune séparation RH / ADMIN) ; DIRECTION en lecture seule (aucune action, 403 sur toute écriture).
- **D-R03 — Statuts** : libellé, aide, couleur, ordre ; liste et transitions inchangées.
- **D-R04 — Niveaux d’alerte d’écart** (révise les seuils de D-E04, pas la source ni le calcul) : chaque niveau actif a un seuil d’écart entier unique de 1 à 4 ; 1 à 4 niveaux actifs ; valeurs initiales Alerte 2, Critique 3, Urgente 4 (codes `ORANGE`, `ROUGE`, `URGENTE`) ; une compétence prend le niveau actif de plus haut seuil ≤ son écart ; tri par seuil décroissant ; seuils appliqués aux détections et recalculs postérieurs, alertes existantes non recalculées ; désactivation : les écarts tombent au niveau inférieur ; titre de notification = libellé ; renotification si le seuil dépasse celui déjà notifié. Conclusions de clôture : valeurs métier, `AUTRE` système.
- **D-R05 — Types de document** : libellé, description, SLA 1–720 h, ordre, actif ; l’échéance d’une demande est figée à sa création (C-M02-02) ; D-F06 vaut pour tout type. Bulletin de paie et attestation de salaire actifs par défaut (recommandation : les désactiver si la RH ne les délivre pas par ce canal).
- **D-R06 — Réglages numériques** (défaut = valeur actuelle) : seuil d’insuffisance des notes 1–5 (3) ; pointages manuels par mois avant alerte 1–31 (3) ; délai de grâce des retards 0–60 min (0, D-P19.d) ; rayon par défaut d’un nouveau site extérieur (20 m) / intérieur (50 m), dans 5–100 m, sans effet sur les sites existants ; durée de campagne (existant, 1–120 j) ; pointage manuel (D-P22, D-P23.a, D-P23.b, ajout du 10/11/2026) : plafond de distance 100–1 000 m (300), délai de demande 15 min–8 h (2 h), délai de décision 4–72 h (24 h) ; congés (D-S07, ajout du 12/11/2026) : jours acquis par mois 0–5 par pas de 0,5 (1,5). Effet sur les calculs postérieurs ; le codage couleur se calcule à la lecture avec le seuil courant.
- **D-R07 — Familles et niveaux** : valeur désactivée non proposée sur la fiche ni au ciblage des templates ; templates et évaluations existants inchangés ; le snapshot d’évaluation garde code et libellé.
- **D-R08 — Types de congé** (révise l’hypothèse 4, § 22) : création par la RH, pièce jointe obligatoire réglable par type sauf `MALADIE` / `MATERNITE` (toujours obligatoire) ; `ANNUEL` système ; type désactivé → 422 `TYPE_CONGE_INACTIF` à la création ; aucun solde rattaché, **sauf `ANNUEL`** qui porte le solde et le décompte (D-S03, 12/11/2026) ; un type créé dans Paramètres n’a jamais de solde.
- **D-R09 — Types de question, échelle, appréciations** : libellés modifiables ; types de question désactivables sauf « Note 1 à 5 » (question d’un type désactivé refusée à l’ajout, 422 ; existantes conservées) ; toujours 5 étoiles ; bornes des appréciations inchangées (7, 10, 14, 17).
- **D-R10 — Écran « Paramètres »** de la Plateforme RH (RH, ADMIN ; DIRECTION en lecture), par domaine : Organisation et personnes, Demandes (dont, au 12/11/2026, les jours fériés D-S02 et les jours acquis par mois D-S07), Documents, Plaintes et formations, Évaluations, Pointage ; par référentiel : tableau (libellé, description, couleur, ordre, actif, nombre d’utilisations, cadenas système), ajout / modification, confirmation, historique. Les listes de tous les écrans web et mobiles lisent ce paramétrage (plus de liste figée dans le code pour ces référentiels). Ajout du 13/11/2026 : section « Import Excel » dans le domaine Organisation et personnes (D-R11).
- **D-R11 — Champs des imports Excel (13/11/2026, fiche `docs/jira/fiche_import_champs_parametrables.md`, Cible).** Paramètres ▸ Organisation et personnes ▸ « Import Excel », onglets « Collaborateurs » et « Soldes de congé » : par champ, en-tête du modèle, présence dans le modèle, ordre, exigence et synonymes reconnus ; réinitialisation et historique. Les champs **fixes** sont des codes de comportement (D-R01 : ni créés ni supprimés) ; règles détaillées en § 5.5, D-I14 à D-I26. Mêmes droits que D-R02.i (RH et ADMIN écrivent, DIRECTION lit). **Ajout du 13/11/2026 (D-I27 à D-I41)** : entrée « Champs personnalisés » dans le même domaine (onglets Collaborateurs et Soldes de congé : libellé, finalité, type, règles, valeurs de liste, visibilité collaborateur, désactivation, suppression si jamais utilisé) ; les champs personnalisés actifs apparaissent dans le tableau « Import Excel » avec la pastille « Personnalisé » et les mêmes réglages que les champs fixes, sans cadenas.

---

## 4. Acteurs et droits d’accès

### 4.1 Rôles métier

| Rôle | Interface | Responsabilités |
|---|---|---|
| **Collaborateur** (`USER`) | Mobile | Soumettre demandes, consulter ses dossiers, répondre aux évaluations, pointer, consulter l’organigramme |
| **Responsable opérationnel (RO)** (`profil_acces=RO` → JWT `{USER, RO}`) | Mobile | Valider les demandes de **son unité**, déclarer une plainte externe, voir les formations de son périmètre |
| **Chef de département** (`profil_acces=RESPONSABLE` → JWT `{USER, RESPONSABLE}`) | Mobile | Origine des demandes de formation ; pas d’accès Plateforme RH (cette vague) |
| **Responsable RH / RRH** (`RH`) | Web (back-office) | Administration complète : référentiel, files, formations, évaluations, plaintes, organigramme |
| **Direction** (`DIRECTION`) | Web (lecture) | Consultation listes / compteurs ; **pas** d’édition, FIFO, RRH, campagnes |
| **Admin technique** (`ADMIN`) | Web | Même périmètre back-office que RH + administration technique |
| **HSE** | Web + Mobile | Catalogue et attributions EPI (**cible M08**) |
| **Technique / Env. & Social** | Web | Destinataires des plaintes **externes** (cible CDC ; notification RH déjà en place) |

Catalogue unique **fiche `profil_acces` = rôles JWT** (story 1 livrée) :

| `profil_acces` | JWT |
|---|---|
| `COLLABORATEUR` | `{USER}` |
| `RO` | `{USER, RO}` |
| `RESPONSABLE` | `{USER, RESPONSABLE}` |
| `RH` | `{USER, RH}` |
| `DIRECTION` | `{USER, DIRECTION}` |
| `ADMIN` | `{USER, ADMIN}` |

`RO` et `RESPONSABLE` sont **distincts** (plus de mapping RO → RESPONSABLE au provisioning). Tout rôle métier **inclut** `USER`. Le profil se décide **sur la fiche** ; l’organigramme n’y touche plus.

Reste ouvert : types congés + PJ (story 7) ; refresh token 7 j (story 6 — ADR).

### 4.2 Matrice d’accès (règle actuelle du code)

| Capacité | Collaborateur | RO | RH / Admin | Direction |
|---|---|---|---|---|
| Login JWT | Oui | Oui | Oui | Oui |
| SPA Plateforme RH | Non | Non | Oui | Oui (lecture) |
| Créer / suivre ses demandes M01–M02–M04–M05 | Oui | Oui | Oui | Oui (mobile) |
| Valider M01 au niveau supérieur | Si manager nœud | Si manager nœud | Non (passe à l’étape RRH)* | Non |
| Approuver / refuser M01 en dernier ressort | Non | Non | Oui | Non |
| File documents M02, dérogation FIFO | Non | Non | Oui | Non (consultation file) |
| Liste RH formations / collaborateurs | Non | Non | Oui | Oui (lecture) |
| Liste RH plaintes (**Cible** D-N01.a, 06/11/2026 : DIRECTION retirée, voir ligne « Plaintes en back-office ») | Non | Non | Oui | Non (403) — aujourd’hui encore lecture dans le code |
| Éditer organigramme / unités / fiches | Non | Non | Oui | Non |
| Consulter organigramme | Oui | Oui | Oui | Oui |
| Campagnes & templates d’évaluation (écriture) | Non | Non | Oui | Non |
| Campagnes / scores (lecture) | Non | Non | Oui | Oui |
| Répondre à son évaluation | Oui | Oui | Oui (en tant que USER) | Oui |
| Consentir / s’enrôler au visage, retirer son consentement (M09, D-P07 — **Livré**) | Oui (mobile) | Oui (mobile) | Oui (mobile, en tant que USER) | Oui (mobile) |
| Lire l’état du réglage vérification faciale (actif, contrôle exigé à date, version et texte du consentement ; **pas** le seuil) (D-P06.d — **Livré**) | Oui (mobile) | Oui (mobile) | Oui | Oui |
| Modifier le réglage vérification faciale (activation + confirmation « cadre légal validé », date de mise en service, seuil, version du texte) (D-P06 — **Livré**) | Non | Non | Oui | Non (lecture) |
| Publier une version du texte de consentement (D-P07.h — **Livré**) | Non | Non | Oui | Non (lecture) |
| Suivi des enrôlements, pointages « sans vérification faciale », historique des déblocages (D-P07 — **Livré**) | Non | Non | Oui | Oui (lecture, aucune action) |
| Débloquer un ré-enrôlement (motif obligatoire ; **jamais le sien → 403**) (D-P07.e — **Livré**) | Non | Non | Oui (autre RH / ADMIN que le bénéficiaire) | Non |
| Recevoir l’alerte « 3 échecs faciaux » (D-P10 — **Livré**) | Si valideur D-H03 | Si valideur D-H03 | Si valideur D-H03 (repli) | Non |
| Paramétrer l’horaire hebdomadaire et les tolérances d’un site (D-P11 — **Livré**) | Non | Non | Oui | Non (lecture) |
| Lire l’horaire hebdomadaire complet d’un site (D-P11.e — **Livré**) | Non | Non | Oui | Oui |
| Voir la fenêtre de pointage du jour du site scanné (D-P16.c — **Livré**) | Oui (mobile) | Oui (mobile) | Oui | Oui |
| Demander des heures supplémentaires pour des collaborateurs (D-P13 — **Livré** ; colonne RO = `RO` ou `RESPONSABLE`) | Non | Si valideur D-H03 de **tous** les bénéficiaires (sinon 403) | Si valideur D-H03 (même règle) | Non |
| Créer une demande d’heures sup **déjà validée** (D-P13.c — **Livré**) | Non | Non | Oui (jamais bénéficiaire → 403) | Non |
| Valider / refuser une demande d’heures sup (D-P13.b — **Livré**) | Non | Non | Oui (**jamais** le demandeur ni un bénéficiaire → 403) | Non |
| Annuler une demande d’heures sup (D-P13.e — **Livré**) | Non | Sa demande `EN_ATTENTE` | Une demande `VALIDEE` dont la fenêtre n’a pas ouvert (`EN_ATTENTE` → 409 ; bénéficiaire → 403) | Non |
| Voir ses heures sup validées et comptées (D-P16.b — **Livré**) | Oui (mobile) | Oui (mobile) | Oui (mobile, en tant que USER) | Oui (mobile) |
| Voir les heures comptées des bénéficiaires de ses propres demandes (D-P16.b — **Livré**) | Non | Oui (mobile, ses demandes seulement ; sinon 403) | Oui (via D-P16.a) | Oui (via D-P16.a, lecture) |
| Suivi et export CSV des heures sup (D-P16.a — **Livré**) | Non | Non | Oui | Oui (lecture, aucune action) |
| Voir le temps de travail par collaborateur × jour × site, totaux et export CSV (D-P17 — **Livré le 06/11/2026** ; colonne RO = `RO` ou `RESPONSABLE`) | Non (403) | Non (403) | Oui | Oui (lecture et export, aucune action) |
| Valider l’évaluation d’un collaborateur en tant que RO (D-E10 — **Cible** ; bouton mobile, après validation du collaborateur et notation de toutes les compétences techniques) | Non | Seulement s’il est le RO de l’évaluation (sinon 403) | Seulement s’il est le RO de l’évaluation (sinon 403) | Seulement s’il est le RO de l’évaluation (sinon 403) |
| Recevoir la notification d’alerte d’écart d’évaluation (D-E07 — **Cible**, temps réel seulement, pas d’e-mail) | Non | Non | RH oui (sauf collaborateur / RO concerné) ; ADMIN seulement en repli | Non |
| Lire la liste et le détail des alertes d’écart (D-E09.a — **Cible**, tranché par le client le 04/11/2026) | Non (403) | Non (403) | Oui | Oui (lecture, aucune action) |
| Prendre en charge / clore une alerte d’écart (D-E08 — **Cible**) | Non | Non | Oui (**jamais** s’il est le collaborateur évalué ou le RO évaluateur → 403) | Non (403) |
| Fiches de détail web, dont la fiche collaborateur 360°, et leur modale d’aperçu (D-N01, D-N01.b — **Cible**, lot 2 UAT) | Non | Non | Oui | Oui (lecture, aucune action), **sauf les plaintes** (D-N01.a) |
| Menu de la Plateforme RH : entrée « Plaintes » / groupe « Paramétrage » (D-N03 — **Cible**, 07/11/2026) | Non | Non | Oui / Oui (ADMIN : idem) | Non / Non au lot 2, Paramètres en lecture au lot 3 |
| Plaintes en back-office : menu, liste (avec ou sans `collaborateurId`), fiche plainte, suivi, onglet de la fiche 360°, recherche `PLT-` (D-N01.a — **Cible**, tranché le 06/11/2026, Q13 ; `PLAINTES_LECTURE`) | Non (sauf les siennes, mobile) | Non (sauf les siennes et la validation d’une externe, C-M04-01) | Oui (RH ; ADMIN par choix par défaut à confirmer) | **Non (403)**, sauf ses propres plaintes sur mobile |
| Lire ses propres notifications, compteur non lues, marquer lu / tout lu (D-NOT01 — **Cible**, lot 2 UAT) | Oui (les siennes seulement) | Oui (les siennes seulement) | Oui (les siennes seulement) | Oui (les siennes seulement ; marquer lu n’est pas une écriture métier) |
| Lire les notifications d’un autre compte (D-NOT01.g) | Non (404) | Non (404) | **Non (404)** | Non (404) |
| Voir sa propre présence sur mobile : pointages, temps du jour, retards (D-N02, D-P19 — **Cible**) | Oui | Oui | Oui (en tant que USER) | Oui (mobile) |
| Fiche annuaire d’un collègue sur mobile (nom, poste, unité, responsable, courriel pro) (D-N02 — **Cible**) | Oui | Oui | Oui | Oui |
| Fiche d’équipe sur mobile : présence et retards (31 j), demandes dont il est valideur (D-N02 — **Cible** ; colonne RO = valideur D-H03, quel que soit le profil) | Si valideur D-H03 du collaborateur | Si valideur D-H03 (sinon 403) | Si valideur D-H03 (sinon 403 sur l’API mobile) | Si valideur D-H03 |
| Voir les notes du responsable et le score consolidé de sa propre évaluation (D-E15 — **Cible**) | Après statut `VALIDEE` seulement | Idem | Idem | Idem |
| Écran Paramètres : lire (D-R02.i — **Cible**, lot 3 UAT) | Valeurs actives utiles à la saisie (API) | Idem | Oui | Oui (écran entier, lecture) |
| Écran Paramètres : créer, modifier, désactiver, supprimer (D-R02 — **Cible** ; droits tranchés le 06/11/2026, ADM-1) | Non (403) | Non (403) | Oui (RH et ADMIN, mêmes droits) | Non (403) |
| Voir son solde de congé, ses mouvements et ses demandes (D-S12 — **Cible**, 12/11/2026) | Oui (mobile, les siens seulement) | Oui (mobile, les siens) | Oui (mobile, en tant que USER) | Oui (mobile, les siens) |
| Voir le disponible du demandeur sur une demande `ANNUEL` à décider (D-S12) | Non | Si valideur de cette demande | Oui (étape RH) | Non |
| Liste des soldes, mouvements d’un collaborateur, export CSV (D-S12) | Non (403) | Non (403) | Oui | Oui (lecture) |
| Ajuster un solde, importer des soldes (D-S08, D-S09) | Non (403) | Non (403) | Oui, **jamais le sien** (403 `AUTO_AJUSTEMENT_INTERDIT`) | Non (403) |
| Annuler un congé approuvé non commencé (D-S06.d, tranché le 12/11/2026) | Non (403, même le sien) | Non (403) | Oui, celui d’un autre avec motif ; **jamais le sien** (403) | Non (403) |
| Importer des collaborateurs (D-I01) | Non (403) | Non (403) | Oui (RH et ADMIN) | Non (403) |
| Lire le paramétrage des champs d’import et son journal (D-I24 — **Cible**, 13/11/2026) | Non (403) | Non (403) | Oui | Oui (lecture) |
| Modifier le paramétrage des champs d’import : en-têtes, modèle, ordre, exigences, synonymes, réinitialisation (D-I24) | Non (403) | Non (403) | Oui (RH et ADMIN, mêmes droits) | Non (403) |
| Créer, modifier, désactiver, supprimer un champ personnalisé et ses valeurs de liste (D-I37 — **Cible**, 13/11/2026) | Non (403) | Non (403) | Oui (RH et ADMIN) | Non (403) ; lecture des définitions : Oui |
| Lire les valeurs personnalisées d’une fiche et leur journal, filtrer la liste, exporter le CSV des collaborateurs (D-I37, D-I40) | Non (403) | Non (403) | Oui | Oui (lecture et export) |
| Modifier les valeurs personnalisées d’une fiche (D-I37) | Non (403) | Non (403) | Oui, **jamais sur sa propre fiche** (403 `AUTO_MODIFICATION_INTERDITE`) | Non (403) |
| Voir ses propres valeurs personnalisées (champs actifs marqués visibles) dans « Mon dossier » et ses mouvements (D-I36) | Oui (mobile, les siennes) | Oui (les siennes ; aucune de son équipe) | Oui (les siennes) | Oui (les siennes) |

Expressions Spring : `BACKOFFICE_LECTURE` = RH\|DIRECTION\|ADMIN ; `BACKOFFICE_ECRITURE` = RH\|ADMIN.  
\*RH/ADMIN traitent l’étape RRH, pas l’étape supérieur (sauf s’ils sont aussi le manager ACTIF du nœud). Jamais sur leur propre demande (D-H03 : 403, un autre RH / ADMIN traite).  
SPA : `ProtectedRoute` exige JWT RH\|DIRECTION\|ADMIN ; Direction = bandeau « Consultation uniquement ».  
Les API collaborateur exigent `hasRole('USER')` ou `isAuthenticated()`.

### 4.3 Authentification

- Login : `POST /api/auth/signin` (identifiant = **matricule** ou e-mail).
- Jeton JWT (issuer gateway). TTL d’accès configurable (`app.jwt.access-ttl-seconds`, défaut **3600 s** dans le code actuel ; CDC : **15 min** + refresh **7 jours** — écart à aligner).
- Claims utiles : `sub`, `roles` / `scope`, identifiant utilisateur.
- Liaison **compte ↔ fiche collaborateur** via `compte_utilisateur_id`.
- À la création d’un collaborateur avec courriel : provisionnement asynchrone du compte (Kafka) + e-mail de bienvenue (mot de passe initial). Les rôles JWT suivent le mapping § 4.1 (`RO` pose `RO`, plus `RESPONSABLE`).
- Un changement ultérieur de `profil_acces` **resynchronise** les rôles du compte lié via Kafka `MAJ_ROLES` (story 2).

---

## 5. M00 — Référentiel RH, structure, organigramme

### 5.1 Unité organisationnelle

<!-- HIÉRARCHIE / M00 — décision PO 27/10/2026 (D-H04) : types de nœud fermés et ordonnés -->

Arbre hiérarchique à **4 niveaux typés** : **Direction Générale** → **Direction** → **Département** → **Service**.

- `code` unique, `libelle`, `actif`
- `type_noeud` ∈ { `Direction Générale`, `Direction`, `Département`, `Service` } (casse et accents tolérés en saisie ; autre valeur → **400**)
- `titre_poste` du management du nœud
- `parent` (optionnel selon le type, voir ci-dessous)
- `manager` (collaborateur assigné au nœud)

**Contraintes**

- **Direction Générale** : **unique**, toujours à la racine (pas de parent).
- **Direction** : toujours rattachée à la Direction Générale ; créée sans parent → rattachée **automatiquement** à la DG (DG inexistante → 400). Ne peut pas être détachée.
- **Département / Service** : parent de niveau **strictement supérieur** (un département sous la DG ou une direction ; un service sous la DG, une direction ou un département). Peuvent être créés **sans parent** : ils sont alors « **à rattacher** ».
- Un service ne contient aucun sous-élément. Un changement de type est refusé s'il devient incompatible avec le parent ou les enfants.
- Code unique (insensible à la casse).
- Un nœud inactif n’apparaît pas dans l’organigramme « standard ».
- Impossible d’affecter un collaborateur sans unité.

### 5.2 Collaborateur (fiche agent)

Données minimales :

- `matricule` unique (sert aussi de login)
- identité (`prenom`, `nom`), `courriel_professionnel`
- `poste`, `fonction`, `qualification_affectation`, `qualite`, `affectation`, `departement_libelle`
- `date_recrutement`
- `statut` (`ACTIF` / autres)
- `profil_acces` : `COLLABORATEUR` \| `RO` \| `RESPONSABLE` \| `RH` \| `DIRECTION` \| `ADMIN` (hors catalogue → 400)
- rattachement **obligatoire** à une unité
- `superieur` (collaborateur, optionnel) — **dérivé** du manager du nœud d’affectation (sync Should — vague hiérarchie H3) ; **ne** constitue **pas** la source de vérité pour valider M01
- **champs personnalisés** définis par la RH (Texte, Nombre, Date, Liste de valeurs ; § 5.5 ter, D-I27 à D-I41, **Cible** 13/11/2026), carte « Informations complémentaires » de la fiche web, modifications tracées (D-I39)

**Règles**

- Un collaborateur **ACTIF** est visible dans l’organigramme de son unité.
- Valideur M01 1er niveau = **manager ACTIF du nœud d’unité** d’affectation du demandeur (snapshot `valideur_attendu` à la création). Un JWT `RO` d’un autre nœud → **403**.
- Si aucun manager actif sur le nœud : la demande M01 saute l’étape supérieur et part directement en **validation RRH**.
- <!-- HIÉRARCHIE / M00 — décision PO vague hiérarchie (D-H01) --> Le manager du **nœud parent** ne valide **pas** automatiquement les demandes des sous-unités : seule l’unité d’affectation compte.
- <!-- HIÉRARCHIE / M01 — décision PO 27/10/2026 (D-H03, SCRUM-23) --> **Exception — personne ne valide sa propre demande** : si le demandeur est lui-même le manager de son nœud, le valideur 1er niveau est le manager ACTIF du **premier nœud ancêtre** qui en a un (chef de service → chef de département → directeur → DG). Sans ancêtre managé (ex. DG) : passage direct en validation RRH.

### 5.3 Organigramme

<!-- HIÉRARCHIE / M00 — décision PO (D-H02) : structure ≠ chaîne d’approbation multi-niveaux -->

L’organigramme est la **structure organisationnelle éditable** (services / unités, parents, effectifs) **et** le lieu où la RH désigne le **responsable de service** (= valideur M01 1er niveau). Ce n’est **pas** une matrice d’approbation N+1 → N+2 → Direction le long de l’arbre.

- **Lecture** : tout utilisateur authentifié (mobile + web).
- **Écriture** (RH) : créer / modifier un nœud, assigner ou retirer un manager, rattacher un parent.
- Assigner / retirer un manager **ne modifie pas** `profil_acces` (`role_workflow` ignoré s’il est encore envoyé).
- Vue : racines → enfants, membres de l’unité, manager du nœud (signal « Sans responsable » critique pour le routage M01).
- UX Plateforme RH : organigramme en cartes par niveaux. Sélection d’une carte, puis actions explicites : créer en dessous **uniquement les types de niveau inférieur** (DG → Direction / Département / Service ; Direction → Département / Service ; Département → Service ; Service → rien), modifier (dont `titre_poste`), rattacher via une liste limitée aux parents valides, nommer ou retirer le responsable. Le rôle d’accès (`profil_acces`) se lit, il ne se change pas depuis cet écran. Direction = lecture seule.
- **D-H05 — Compteurs de la Structure RH (recette UAT du 06/11/2026, STR-1, choix par défaut).** Les compteurs se font **par type de nœud D-H04**, sur les nœuds actifs : Direction générale, Directions, Départements, Services, « À rattacher » ; « Unités sans responsable » compte les nœuds actifs de tout type sans manager actif (signal de routage M01 vers la RRH) ; le mot « unités » désigne l’ensemble des nœuds et n’est jamais employé pour « services ». La somme Direction générale + Directions + Départements + Services = nombre total de nœuds actifs. Hygiène du référentiel (données, pas de contrôle bloquant ajouté) : libellé conforme au type (pas de « Direction … » typé Département), pas de doublon de libellé sous un même parent, code lisible, et en principe un collaborateur ne manage qu’un nœud (un contrôle bloquant « un responsable = un nœud » n’est **pas** une règle à ce jour : à trancher par le client si souhaité).
- **D-H06 — Intitulé du rôle d’un responsable (recette UAT du 06/11/2026, lot 1, choix par défaut).** L’intitulé affiché d’un manager de nœud (organigramme web et mobile, fiches, listes) est dérivé du **type du nœud qu’il manage** (D-H04), ou du `titre_poste` du nœud s’il est renseigné : Direction générale → « Directeur général », Direction → « Directeur », Département → « Chef de département », Service → « Chef de service » ; un collaborateur qui ne manage aucun nœud affiche son `poste`. Le `profil_acces` ne sert plus d’intitulé : il n’apparaît que dans « Droits d’accès », libellés Collaborateur · Responsable opérationnel · Responsable (département ou direction) · Ressources humaines · Direction (consultation) · Administrateur (constat : directeurs de profil `RESPONSABLE` étiquetés « Chef de département »).
- <!-- D-H04 --> **Sans sélection**, « Ajouter » crée une direction (rattachée à la DG) ou un département / service **à rattacher**. Dès qu’il existe des éléments à rattacher, l’écran se partage : à **gauche** la liste « À rattacher », à **droite** la hiérarchie complète. Un élément à rattacher se **glisse-dépose** sur une carte de niveau supérieur (cibles valides mises en évidence, cibles interdites grisées) ; le dépôt est **confirmé** (ancien → nouveau parent, SCRUM-6). Les éléments déjà dans la hiérarchie se déplacent par « Rattacher… ».

### 5.4 Provisionnement de compte

À la création d’une fiche avec courriel :

1. Événement Kafka `collaborateur.compte.demande`
2. `svc-identite-acces` crée l’utilisateur (username = matricule) si inexistant
3. Rôles dérivés du `profil_acces`
4. Événement `collaborateur.compte.cree` → liaison `compte_utilisateur_id`
5. E-mail de bienvenue avec mot de passe initial

**Contraintes** : matricule ≤ 100 caractères ; courriel unique côté comptes ; pas de double compte pour un même matricule.

État du code relevé le 12/11/2026 (`CollaborateurCreationRequest`, `ReferentielRhService.creerCollaborateur`) : la création manuelle exige matricule (≤ 64), prénom, nom, **courriel**, statut, unité, et crée **toujours** un compte (mot de passe initial saisi par le RH, ≥ 8 caractères) sauf liaison à un compte existant ; le `superieur` saisi est **ignoré** (dérivé du manager du nœud, H3).

### 5.5 Import en masse des collaborateurs depuis un fichier Excel (D-I01 à D-I12 — besoin de l’utilisateur du 12/11/2026, fiche `docs/jira/fiche_soldes_import.md`, **Cible** ; décisions de l’utilisateur marquées « tranché », le reste = choix par défaut à confirmer client, § 23)

Besoin : « un RH ou un ADMIN importe la liste des collaborateurs depuis un fichier Excel au format intelligent : colonnes reconnues même si les en-têtes varient, aperçu avec les erreurs ligne par ligne, puis import en masse, en créant ou en mettant à jour les fiches ».

- **D-I01 — Qui et où.** RH et ADMIN (mêmes droits, `BACKOFFICE_ECRITURE`) depuis « Collaborateurs ▸ Fiches collaborateurs », bouton « Importer ». DIRECTION : ni bouton ni API (403). Collaborateur, responsable : 403. Identité de l’auteur lue dans le JWT.
- **D-I02 — Fichier (tranché pour la taille et les formats).** `.xlsx` (première feuille contenant une ligne d’en-tête reconnue) ou `.csv` (séparateur `;` ou `,` détecté, UTF-8 avec ou sans BOM ou Windows-1252). **10 Mo** au plus (sinon 413 `FICHIER_TROP_VOLUMINEUX`), **5 000 lignes de données** au plus (sinon 422 `TROP_DE_LIGNES`) ; lignes entièrement vides ignorées et non comptées. Autre format (`.xls`, `.xlsm`, `.ods`, fichier protégé par mot de passe, fichier illisible) → 400 `FORMAT_NON_SUPPORTE`. Cellule à formule : valeur calculée ; date Excel (numéro de série) acceptée. Un modèle `.xlsx` avec les en-têtes canoniques est téléchargeable depuis l’écran.
- **D-I03 — Reconnaissance des colonnes.** Ligne d’en-tête = première ligne, parmi les 10 premières, qui contient au moins 2 en-têtes reconnus (sinon 422 `EN_TETES_NON_RECONNUS`). Comparaison après normalisation (précisée le 12/11/2026, Q3) : minuscules ; accents retirés ; mentions « (obligatoire) » et astérisques retirées ; **toute ponctuation ou symbole (apostrophe, tiret, point, barre oblique, soulignement, °, parenthèses) remplacé par une espace** ; espaces multiples réduits et espaces de bord retirés ; puis l’en-tête est **coupé à son premier mot composé uniquement de chiffres** (« Solde au 30/11 » → « solde au 30 11 » → « solde au » ; « Unité d’affectation » → « unite d affectation » ; « N° matricule » → « n matricule » ; « e_mail » → « e mail »). Un en-tête correspond à un synonyme s’il lui est **égal** après ces opérations (pas de recherche partielle) ; ordre des colonnes libre. Synonymes initiaux (liste figée dans ce lot, extensible par ticket ; **depuis le 13/11/2026, administrable par la RH dans Paramètres, D-I14 à D-I26** : sont reconnus l’en-tête réglé de chaque champ et ses synonymes actifs ; les synonymes par défaut amorcés sont ceux du code livré fdb20cf, un peu plus nombreux que le tableau ci-dessous) :

  | Champ | En-têtes reconnus (normalisés) |
  |---|---|
  | matricule | matricule, mat, n matricule, numero matricule, code agent, identifiant, id employe |
  | prénom | prenom, first name |
  | nom | nom, nom de famille, last name |
  | courriel | courriel, courriel professionnel, email, e mail, mail, adresse mail, adresse e mail |
  | unité | unite, code unite, unite d affectation, service, structure |
  | poste | poste, intitule du poste, libelle du poste |
  | fonction | fonction |
  | qualité | qualite |
  | affectation (texte libre) | affectation |
  | date de recrutement | date de recrutement, date d embauche, date d entree, embauche |
  | statut | statut, etat |
  | profil d’accès | profil, profil d acces, droits d acces, role |
  | famille métier | famille, famille metier |
  | niveau de séniorité | niveau, seniorite, niveau de seniorite |

  Une colonne non reconnue est **ignorée** et signalée dans l’aperçu (« Colonne ignorée : … »). Deux colonnes reconnues pour le même champ → erreur de fichier `COLONNE_EN_DOUBLE`, à corriger dans l’aperçu. **L’aperçu montre la correspondance colonne → champ et le RH peut la corriger** (liste déroulante par colonne, « Ignorer » compris) ; l’analyse est refaite après correction. « Nom et prénom » dans une seule colonne n’est pas découpé (colonne ignorée, signalée). Une colonne `supérieur` est ignorée et signalée : le supérieur est dérivé du manager du nœud (H3, comme en saisie manuelle).
- **D-I04 — Création ou mise à jour (tranché).** Matricule comparé sans casse ni espaces de bord. Matricule inconnu → **Création** ; connu → **Mise à jour** des seules colonnes présentes ; **une cellule vide n’efface jamais** une valeur existante (l’import ne vide pas de champ). Une mise à jour qui ne change rien est affichée « Inchangée » et ne crée aucune trace. Le matricule lui-même n’est jamais modifié par l’import.
- **D-I05 — Champs obligatoires.** Création : matricule, prénom, nom, unité (C-ORG-01) ; statut absent → `ACTIF` ; profil absent → `COLLABORATEUR` ; **courriel obligatoire seulement si la case « Créer les comptes d’accès » est cochée** (ligne sans courriel, case cochée → erreur `COURRIEL_OBLIGATOIRE`). Mise à jour : seul le matricule. Ce sont les **exigences minimales** : depuis le 13/11/2026 la RH peut en exiger davantage (D-I15 à D-I18), jamais moins (D-I16). Longueurs et formats = ceux de la saisie manuelle (prénom / nom ≤ 120, poste ≤ 255, matricule ≤ 64…), sinon erreur `VALEUR_TROP_LONGUE` / `FORMAT_INVALIDE`.
- **D-I06 — Résolution des références.**
  - a. **Unité** : par code (sans casse) puis, à défaut, par libellé exact (sans casse ni accents) parmi les nœuds actifs. Inconnue → `UNITE_INCONNUE` ; inactive → `UNITE_INACTIVE` ; libellé porté par plusieurs nœuds → `UNITE_AMBIGUE` (utiliser le code). L’import ne crée jamais d’unité.
  - b. **Statut, famille, niveau** : code ou libellé d’une valeur **active** du paramétrage (§ 3.5) ; sinon `VALEUR_INCONNUE` (le nom de la colonne est rappelé).
  - c. **Profil d’accès** : code ou libellé D-H06 (« Collaborateur », « Responsable opérationnel », « Responsable »…). **Seuls `COLLABORATEUR`, `RO` et `RESPONSABLE` sont importables** ; `RH`, `DIRECTION`, `ADMIN` → `PROFIL_NON_IMPORTABLE` ; une mise à jour qui changerait le profil d’une fiche `RH`, `DIRECTION` ou `ADMIN` → même erreur (les droits élevés se donnent un par un sur la fiche, tracés).
  - d. **Date de recrutement** : `jj/mm/aaaa`, `aaaa-mm-jj` ou date Excel ; au plus un an après la date du jour ; sinon `DATE_INVALIDE`.
  - e. **Courriel** : format valide ; unique parmi les fiches et dans le fichier (sans casse) → sinon `COURRIEL_EN_DOUBLE`. Mise à jour du courriel d’une fiche déjà liée à un compte : mêmes contrôles que la modification manuelle.
- **D-I07 — Erreurs et avertissements par ligne.** Numéro de ligne = numéro de la ligne dans le fichier. Erreurs (ligne non importable) : `MATRICULE_OBLIGATOIRE`, `MATRICULE_EN_DOUBLE_FICHIER` (toutes les occurrences en erreur), `CHAMP_OBLIGATOIRE` (champ nommé), `COURRIEL_OBLIGATOIRE`, `COURRIEL_EN_DOUBLE`, `UNITE_INCONNUE`, `UNITE_INACTIVE`, `UNITE_AMBIGUE`, `VALEUR_INCONNUE`, `PROFIL_NON_IMPORTABLE`, `DATE_INVALIDE`, `FORMAT_INVALIDE`, `VALEUR_TROP_LONGUE`, `LIGNE_MODIFIEE_DEPUIS_ANALYSE` (à la confirmation, D-I13.d). Erreurs de fichier : `COLONNE_EN_DOUBLE`, `COLONNE_MATRICULE_ABSENTE` (D-I13.c). Avertissements (ligne importée) : colonne ignorée, « Compte non créé : courriel absent » (case décochée ou ligne en mise à jour), « Compte déjà existant ». Chaque erreur est un message en français qui nomme la colonne et la valeur fautive (D-L01, aucun code brut à l’écran).
- **D-I08 — Aperçu, puis confirmation (atomicité).** L’analyse **n’écrit rien**. L’aperçu affiche : totaux (Créations, Mises à jour, Inchangées, Lignes en erreur, Avertissements), tableau paginé ligne par ligne (n° de ligne, matricule, nom, action « Création » / « Mise à jour » / « Inchangée » / « Erreur », détail des erreurs, et pour une mise à jour les champs modifiés avant → après), filtre « Erreurs seulement ». **À la confirmation, seules les lignes sans erreur sont importées**, en une seule transaction (une panne technique n’importe aucune ligne) ; les lignes en erreur sont téléchargeables en `.xlsx` (colonnes d’origine + colonne « Erreurs ») pour correction et nouvel import (l’import étant par matricule, le rejouer est sans risque). Confirmation impossible si aucune ligne n’est importable (bouton inactif ; API → 422 `AUCUNE_LIGNE_IMPORTABLE`). L’analyse est **refaite au serveur à la confirmation** : une ligne devenue invalide entre-temps est rejetée et comptée dans le compte rendu. Une analyse expire au bout de **30 minutes** ou dès qu’elle est confirmée (409 `IMPORT_EXPIRE` / `IMPORT_DEJA_CONFIRME`) ; une seule confirmation à la fois pour toute la société (409 `IMPORT_EN_COURS`).
- **D-I09 — Comptes d’accès (tranché).** Case « Créer les comptes d’accès » **décochée par défaut**, valable pour tout le fichier. Cochée : chaque ligne **créée** avec un courriel reçoit un compte comme lors de la création manuelle (§ 5.4 : identifiant = matricule, rôles du profil, courriel de bienvenue) ; le mot de passe initial est **généré par le serveur** (aléatoire, ≥ 12 caractères), transmis seulement par le courriel de bienvenue, jamais affiché, journalisé ni renvoyé par l’API. Les comptes sont demandés **après la validation de la transaction**. Une mise à jour ne crée pas de compte. Décochée : la fiche est créée **sans compte** (nouveau cas : la saisie manuelle crée toujours un compte). Créer plus tard le compte d’une fiche importée sans compte = hors périmètre de ce lot (§ 23).
- **D-I10 — Compte rendu et traces.** Après confirmation : nombre de fiches créées, mises à jour, inchangées, rejetées, comptes demandés. Journal d’import conservé 5 ans (C-L-02) : auteur (JWT), date, nom du fichier, case comptes, totaux ; chaque fiche créée ou modifiée garde la trace « Import du jj/mm/aaaa par Prénom Nom » avec les champs modifiés avant → après. Le **fichier brut** n’est pas conservé après l’analyse (minimisation, C-L-03) ; seul le **contenu extrait** (valeurs des cellules, toutes colonnes, ignorées comprises) est gardé avec l’analyse, lisible par son seul auteur, pour la correction de correspondance, la confirmation et le fichier des erreurs, puis **purgé 30 minutes après la dernière action** (analyse, nouvelle correspondance ou confirmation) ; le journal (D-I13.e) ne garde que matricules, actions et champs modifiés (précision Q6).
- **D-I11 — Sécurité du fichier.** Lecture en flux avec limites (taille décompressée, nombre de cellules) contre les archives piégées ; macros et liens externes ignorés ; dans le fichier des erreurs téléchargé, une valeur qui commence par `=`, `+`, `-` ou `@` est préfixée d’une apostrophe (injection de formule). Aucune donnée du fichier n’est envoyée hors du SI.
- **D-I12 — Effets.** Les fiches créées entrent dans l’organigramme et les traitements existants (évaluations, pointage, solde de congé D-S07) comme une fiche saisie à la main ; un changement d’unité recalcule le supérieur dérivé (H3) ; un changement de profil resynchronise les rôles du compte (story 2). Pas de notification au collaborateur hors le courriel de bienvenue. Un statut `ARCHIVE` importé a **exactement l’effet d’un changement de statut manuel** sur la fiche (compte, organigramme, supérieur dérivé) ; l’import n’ajoute aucun effet propre (précision Q22).
- **D-I13 — Précisions après la relecture du testeur (12/11/2026, Q4 à Q8, Q16, Q18, Q19, Q21, Q23 ; choix par défaut, § 23).**
  - a. (Q4) `PROFIL_NON_IMPORTABLE` seulement si le profil **changerait** : une fiche `RH` dont la colonne profil vaut « RH » n’est pas en erreur (champ inchangé).
  - b. (Q5) `COURRIEL_EN_DOUBLE` dans le fichier : **toutes** les occurrences sont en erreur (comme le matricule). Courriel identique à celui de la fiche mise à jour elle-même : pas un doublon.
  - c. (Q18) **Erreur de fichier** (`COLONNE_EN_DOUBLE`, colonne matricule non attribuée → `COLONNE_MATRICULE_ABSENTE`) : l’aperçu montre les lignes analysées avec les colonnes non ambiguës, mais la confirmation est impossible (422 `ERREUR_DE_FICHIER`) tant que la correspondance n’est pas corrigée.
  - d. (Q7) La confirmation **refait l’analyse** ; une ligne dont l’action a changé (Création devenue Mise à jour parce que le matricule a été créé entre-temps) ou dont la fiche a été modifiée après l’analyse est **rejetée** (`LIGNE_MODIFIEE_DEPUIS_ANALYSE`) et figure dans le fichier des erreurs : on ne remplace jamais une donnée saisie entre l’aperçu et la confirmation.
  - e. (Q19) **Historique des imports** sur l’écran d’import : date, auteur, type (Collaborateurs / Soldes), nom du fichier (sans chemin), case comptes, totaux, et pour chaque ligne importée ou rejetée le matricule, l’action et les champs modifiés avant → après ; RH, ADMIN, DIRECTION en lecture ; conservé 5 ans. Pas d’onglet d’historique ajouté à la fiche dans ce lot.
  - f. (Q16) « Lignes importables » = Créations + Mises à jour (les « Inchangées » ne comptent pas) ; un fichier sans aucune création ni mise à jour → confirmation impossible (422 `AUCUNE_LIGNE_IMPORTABLE`). Le compte rendu donne créées, mises à jour, inchangées, rejetées, comptes demandés.
  - g. (Q8) Les comptes sont demandés de façon asynchrone après validation : le compte rendu indique « comptes demandés » (pas « créés ») ; un échec de création de compte suit le traitement de la création manuelle (fiche conservée, sans compte) ; pas de nouvel essai depuis l’import (besoin séparé, § 23).
  - h. (Q21) 10 Mo = **10 485 760 octets** (accepté ; un octet de plus → 413). Limites anti-archive piégée : contenu décompressé ≤ 100 Mo, ≤ 500 000 cellules lues, rapport de compression ≤ 100 ; au-delà → 400 `FICHIER_TROP_COMPLEXE`, sans indisponibilité du service. La chaîne gateway / nginx doit accepter au moins 11 Mo et renvoyer le 413 en JSON (architecte).
  - i. (Q23) **Un seul verrou** de confirmation pour tous les imports (collaborateurs et soldes) : 409 `IMPORT_EN_COURS` ; verrou libéré après échec ou arrêt du service. Analyse d’un autre utilisateur (même RH / ADMIN) → 404 `ANALYSE_INTROUVABLE` ; analyse confirmée → toujours 409 `IMPORT_DEJA_CONFIRME`, même après 30 minutes ; analyse non confirmée expirée → 409 `IMPORT_EXPIRE` pendant 24 h, puis 404.
  - j. Comparaison d’une mise à jour : valeurs comparées après suppression des espaces de bord, à la casse près (« développeur » → « Développeur » est une modification) ; matricule lu en texte (cellule numérique 12345 → « 12345 », zéros de tête conservés si la cellule est du texte).
  - k. Délais visés (à valider par l’architecte) : analyse de 5 000 lignes ≤ 10 s, confirmation ≤ 60 s ; aperçu paginé par 50 lignes.

#### 5.5 bis Champs de l’import paramétrables (D-I14 à D-I26 — besoin de l’utilisateur du 13/11/2026, fiche `docs/jira/fiche_import_champs_parametrables.md`, **Cible**)

Besoin (texte de l’utilisateur) : « rend les champs dans excel parametrable ». **Tranché par l’utilisateur le 13/11/2026** : dans Paramètres, pour l’import des collaborateurs **et** celui des soldes, la RH règle (1) les colonnes du modèle et leur ordre, (2) le caractère obligatoire ou facultatif des champs, le matricule restant toujours obligatoire, (3) ses propres synonymes d’en-têtes (« Mle » = Matricule), (4) les en-têtes écrits dans le modèle (« Courriel » → « E-mail »). Le reste = choix par défaut à confirmer client (§ 23). Plateforme RH seulement (pas de mobile).

- **D-I14 — Principe.** Les champs importables sont des **codes de comportement** (D-R01) : chacun porte une règle de traitement. Liste fermée : **Collaborateurs** (14) Matricule, Prénom, Nom, Courriel, Unité, Poste, Fonction, Qualité, Affectation, Date de recrutement, Statut, Profil d’accès, Famille métier, Niveau de séniorité ; **Soldes** (3) Matricule, Solde, Motif. Ni création ni suppression de champ **fixe** (405 `PARAMETRE_COMPORTEMENT`). **Amendé le 13/11/2026 (D-I27, tranché par l’utilisateur)** : la liste des champs fixes reste fermée, mais la RH peut y **ajouter des champs personnalisés** (Texte, Nombre, Date, Liste de valeurs) par une API distincte (§ 5.5 ter) ; un nouveau champ fixe (avec une règle de traitement propre) reste un ticket. Par champ, la RH règle : **en-tête du modèle**, **présence dans le modèle**, **ordre**, **exigence**, **synonymes**. Un seul paramétrage par type d’import pour toute la société. Valeurs initiales = celles du code livré (fdb20cf), amorcées de façon idempotente.
- **D-I15 — Niveaux d’exigence.** `FACULTATIF` ; `CREATION` « Obligatoire à la création » (cellule exigée sur une ligne Création, sans effet sur une Mise à jour) ; `TOUJOURS` « Toujours obligatoire » (cellule exigée sur toute ligne, et colonne exigée dans le fichier). Soldes : `FACULTATIF` ou `TOUJOURS` seulement (aucune ligne n’y crée de fiche) ; autre valeur → 400 `EXIGENCE_INVALIDE`. Défauts : Collaborateurs Matricule `TOUJOURS`, Prénom / Nom / Unité `CREATION`, autres `FACULTATIF` ; Soldes Matricule et Solde `TOUJOURS`, Motif `FACULTATIF`.
- **D-I16 — Champs verrouillés.** Exigence minimale non abaissable et champ jamais retiré du modèle, sinon 422 `CHAMP_VERROUILLE` : Collaborateurs — **Matricule** `TOUJOURS` (clé de rapprochement D-I04) ; **Prénom, Nom, Unité** au moins `CREATION` (création de fiche, C-ORG-01) ; Soldes — **Matricule** et **Solde** `TOUJOURS`. **Courriel** : minimum `FACULTATIF`, retirable du modèle ; la règle D-I05 (exigé si « Créer les comptes » est coché, `COURRIEL_OBLIGATOIRE`) s’applique toujours en plus. Statut et profil gardent leur valeur par défaut (`ACTIF`, `COLLABORATEUR`) tant qu’ils sont facultatifs.
- **D-I17 — Obligatoire ⇒ dans le modèle.** Un champ d’exigence `CREATION` ou `TOUJOURS` figure toujours dans le modèle (422 `CHAMP_OBLIGATOIRE_HORS_MODELE`).
- **D-I18 — Effet de l’exigence à l’analyse et à la confirmation.** Champ `TOUJOURS` sans colonne attribuée → erreur de fichier `COLONNE_OBLIGATOIRE_ABSENTE` (matricule : `COLONNE_MATRICULE_ABSENTE`, solde : `COLONNE_SOLDE_ABSENTE`, inchangés), même traitement que D-I13.c ; cellule vide → erreur de ligne `CHAMP_OBLIGATOIRE` qui nomme le champ (solde vide : `SOLDE_OBLIGATOIRE`, inchangé ; motif `TOUJOURS` vide : `CHAMP_OBLIGATOIRE`, sans repli sur le motif global, qui reste obligatoire à l’écran, D-S09.c). Champ `CREATION` : ligne Création sans valeur (colonne absente comprise) → `CHAMP_OBLIGATOIRE` ; lignes Mise à jour non concernées. Une cellule vide n’efface toujours rien (D-I04).
- **D-I19 — Modèle téléchargé et champ retiré.** Le modèle contient les seuls champs « dans le modèle », dans l’ordre réglé, avec l’en-tête réglé (une ligne d’en-têtes, rien d’autre). Retirer un champ du modèle **ne change que le modèle** : une colonne de ce champ présente dans un fichier reste reconnue, proposée dans la correspondance et importée (le modèle est un guide, pas un filtre ; la RH peut choisir « Ignorer » dans l’aperçu). L’ordre réglé n’a aucun effet sur la lecture (ordre des colonnes libre, D-I03).
- **D-I20 — En-tête du modèle.** 2 à 80 caractères ; forme normalisée (D-I03) d’au moins 2 caractères ; ne commence pas par `=`, `+`, `-`, `@`, une tabulation ou un retour chariot (injection de formule) → sinon 400 `LIBELLE_INVALIDE`. Unique dans le type d’import après normalisation, et sans conflit avec un synonyme actif d’un autre champ → sinon 400 `LIBELLE_EN_DOUBLE` (message qui nomme le champ). L’en-tête réglé est **toujours reconnu** pour son champ, de sorte qu’un modèle téléchargé est toujours réimportable. Au changement d’en-tête, **l’ancien en-tête est ajouté automatiquement comme synonyme** (origine RH) du même champ, sauf s’il l’est déjà : les fichiers faits avec l’ancien modèle restent reconnus. L’en-tête ne sert qu’à l’import (modèle, correspondance, messages d’erreur) : les écrans de la fiche gardent leurs libellés.
- **D-I21 — Synonymes.** Deux origines : **par défaut** (amorcés depuis le code ; désactivables et réactivables, jamais supprimés → 409 `PARAMETRE_SYSTEME`) et **ajoutés par la RH** (supprimables). Texte saisi 2 à 80 caractères, forme normalisée D-I03 d’au moins 2 caractères (« N° » → « n » refusé, « 31/12 » → vide refusé) → sinon 400 `SYNONYME_INVALIDE` ; la forme normalisée est montrée à la RH. **Unicité** : dans un même type d’import, une forme normalisée n’appartient qu’à un seul champ parmi les noms **actifs** (synonymes actifs et en-têtes réglés), donc sans casse, sans accents ni ponctuation → 400 `SYNONYME_EN_DOUBLE` « déjà reconnu pour le champ … » (même champ ou autre) ; la réactivation d’un synonyme est soumise au même contrôle. Les deux types d’import sont indépendants (« Mle » peut exister dans les deux). **30 synonymes** au plus par champ, actifs et inactifs comptés → 422 `SYNONYMES_MAX`. Pas de reconnaissance partielle (D-I03).
- **D-I22 — Réinitialisation.** « Rétablir les valeurs par défaut » par type d’import : en-têtes, présence, ordre, exigences par défaut, synonymes par défaut réactivés, **synonymes ajoutés par la RH supprimés** ; confirmation qui nomme le type d’import et annonce le nombre de synonymes supprimés (C-UX-04) ; une entrée de journal « Réinitialisation » ; l’autre type d’import n’est pas touché.
- **D-I23 — Journal et version.** Chaque modification est journalisée (auteur lu dans le JWT, date, type d’import, champ, attribut, avant → après, en clair), conservée 5 ans (C-L-02), lisible par RH, ADMIN et DIRECTION. Version optimiste par type d’import, incrémentée par toute écriture : version périmée → 409 `PARAMETRE_MODIFIE_ENTRE_TEMPS`, rien n’est modifié. Prise en compte sur le modèle et les nouvelles analyses en moins d’une minute (D-R02).
- **D-I24 — Droits.** RH et ADMIN modifient (mêmes droits, D-R02.i) ; DIRECTION lit le paramétrage et son journal (écran Paramètres en lecture seule) mais n’importe toujours pas (D-I01) ; collaborateur et responsable : 403. Téléchargement du modèle inchangé (RH, ADMIN).
- **D-I25 — Analyse en cours.** Une analyse **fige le paramétrage** de sa création (en-têtes, synonymes actifs, exigences, ordre) : la correction de correspondance, la confirmation (analyse refaite, D-I13.d) et le fichier des lignes en erreur l’utilisent ; un paramétrage modifié ensuite ne s’applique qu’aux nouvelles analyses. Ainsi une confirmation ne fait jamais apparaître une erreur que l’aperçu n’a pas montrée.
- **D-I26 — Lignes en erreur, historique et assistant.** Le fichier des lignes en erreur garde **les en-têtes d’origine du fichier importé**, dans l’ordre d’origine, + « Erreurs » (inchangé, D-I08) ; ses messages nomment le champ par l’en-tête réglé figé dans l’analyse. L’historique des imports (D-I13.e) nomme les champs modifiés par le nom du champ de la fiche, indépendant du paramétrage. Dans l’assistant, la liste de correspondance suit l’ordre et les en-têtes réglés et indique l’exigence ; quand la RH attribue à la main une colonne **non reconnue**, une case « Retenir « … » comme synonyme de … » (décochée par défaut) ajoute ce synonyme pour les imports suivants (mêmes contrôles et droits que D-I21, un refus n’empêche pas la correction de correspondance).

#### 5.5 ter Champs personnalisés (D-I27 à D-I41 — besoin de l’utilisateur du 13/11/2026, fiche `docs/jira/fiche_import_champs_parametrables.md` partie 2, tickets T5 à T12, **Cible**)

Besoin (texte de l’utilisateur) : « je ne peux pas ajouter des colonne ?? je vais ajouter aussi des column (utiliser peut etre le mecanisme de aditionalattributes) ». Constat : aucun mécanisme d’attributs additionnels n’existe (fiche `rh_collaborateur` et mouvement de solde à colonnes fixes), ni export CSV de la liste des collaborateurs, ni journal des modifications d’une fiche. **Tranché par l’utilisateur le 13/11/2026** : la RH définit des champs personnalisés dans Paramètres, qui deviennent des colonnes de l’import avec les mêmes réglages que les champs fixes ; types **Texte, Nombre, Date, Liste de valeurs** ; affichés sur la **fiche web** (lecture, modification RH tracée), dans le **filtre** de la liste et l’**export CSV**, et sur **mobile en lecture** (« Mon dossier », ses propres valeurs) ; portée : import des **collaborateurs et** des **soldes**. Le reste = choix par défaut à confirmer client (§ 23). Stockage (colonne JSON ou table de valeurs) : choix de l’architecte.

- **D-I27 — Principe (tranché).** Par type d’import, la RH crée des champs personnalisés. Type `collaborateurs` : donnée de la **fiche collaborateur**. Type `soldes` : donnée du **mouvement « Ajustement »** (D-S05, D-I38). La liste des champs fixes reste fermée (D-I14 amendée).
- **D-I28 — Identité.** Code technique généré à la création (`PERSO_` + libellé en majuscules sans accents ni ponctuation, ≤ 40 caractères, suffixe `_2`, `_3`… s’il est pris), **immuable**, montré seulement dans Paramètres ; **libellé** (nom du champ sur la fiche) 2 à 80 caractères, **modifiable**, unique dans le type d’import sans casse ni accents parmi les libellés des champs fixes et personnalisés (actifs ou non), ne commençant pas par `=`, `+`, `-`, `@`, tabulation ou retour chariot (400 `LIBELLE_INVALIDE` / `LIBELLE_EN_DOUBLE`) ; **finalité** obligatoire, 5 à 200 caractères (minimisation, C-L-03). Un changement de libellé vaut partout pour l’avenir (D-R02) et ne change pas l’en-tête du modèle.
- **D-I29 — Règles par type.**
  - a. **Texte** : une ligne, longueur maximale réglable 1 à 500 (défaut 100) ; espaces de bord retirés, caractères de contrôle refusés ; trop long → `VALEUR_TROP_LONGUE`.
  - b. **Nombre** : 0 à 4 décimales (défaut 0) ; minimum et maximum facultatifs, compris entre −999 999 999 et 999 999 999 (minimum ≤ maximum) ; virgule ou point décimal, espaces retirés, aucun séparateur de milliers ; zéros finaux admis (« 42,0 » = 42) ; plus de décimales significatives que réglé → `VALEUR_INVALIDE` (**jamais arrondi**, comme D-S09.d) ; hors bornes → `VALEUR_HORS_BORNES` ; non numérique → `FORMAT_INVALIDE`. Nombre Excel issu d’une formule arrondi à 9 décimales avant contrôle.
  - c. **Date** : `jj/mm/aaaa`, `aaaa-mm-jj` ou date Excel (D-I06.d) ; sans heure ; bornes facultatives, défaut 01/01/1900 – 31/12/2100 ; invalide → `DATE_INVALIDE` ; hors bornes → `VALEUR_HORS_BORNES`.
  - d. **Liste de valeurs** : choix unique ; 1 à 100 valeurs ; chaque valeur a un code généré immuable, un libellé 1 à 80 caractères unique dans le champ (sans casse ni accents, pas de premier caractère `=`, `+`, `-`, `@`), un ordre et un état actif ; au moins une valeur active (422 `LISTE_SANS_VALEUR_ACTIVE`). Valeur désactivée : refusée à la saisie et à l’import, conservée là où elle est utilisée et affichée « (inactive) », proposée dans le filtre si utilisée ; supprimée seulement si jamais utilisée (409 `PARAMETRE_UTILISE`). À l’import, reconnue par libellé ou code, sans casse ni accents ; inconnue ou inactive → `VALEUR_INCONNUE`.
  - e. Règles incohérentes à la définition → 400 `REGLE_INVALIDE`.
- **D-I30 — Modifier une définition.** Le **type** n’est modifiable que si le champ n’a aucune valeur enregistrée (sinon 409 `PARAMETRE_UTILISE`, avec le nombre de fiches ou de mouvements). Les **règles** (longueur, décimales, bornes, valeurs de liste) se resserrent ou s’élargissent à tout moment : elles s’appliquent aux saisies suivantes ; les valeurs existantes sont conservées, jamais revalidées ni effacées.
- **D-I31 — Nombre de champs.** 30 champs personnalisés au plus par type d’import, actifs et inactifs comptés (422 `CHAMPS_PERSO_MAX`).
- **D-I32 — Désactivation sans perte, suppression limitée.** Désactiver un champ : il sort du modèle, son exigence revient à « Facultatif », il n’est plus reconnu à l’import (colonne ignorée et signalée), n’apparaît plus dans les formulaires, les filtres, l’export ni sur mobile ; ses **valeurs sont conservées** et restent lisibles (RH, ADMIN, DIRECTION) dans un bloc « Champs désactivés » de la fiche ou du détail du mouvement. Réactiver : retour tel quel, « Facultatif », en fin de modèle, sous contrôle d’unicité D-I34. **Supprimer** : seulement si aucune valeur n’a jamais été enregistrée (sinon 409 `PARAMETRE_UTILISE`). Purge des valeurs d’un champ désactivé : besoin séparé (§ 23).
- **D-I33 — Réglages d’import.** Mêmes réglages que les champs fixes (en-tête D-I20, présence et ordre dans le modèle D-I19, exigence D-I15 / D-I17 / D-I18, synonymes D-I21, analyse figée D-I25, assistant D-I26), sans verrou D-I16 ; `soldes` : Facultatif ou Toujours seulement. Création : « Facultatif », dans le modèle, dernière position, en-tête = libellé. Le tableau d’enregistrement des réglages (P2) liste tous les champs **actifs** (champ inactif → 422 `CHAMP_INACTIF`). **L’exigence ne vaut que pour l’import** : sur la fiche, à la création manuelle d’une fiche et à l’ajustement manuel d’un solde, les champs personnalisés sont facultatifs.
- **D-I34 — Espace de noms commun et réinitialisation.** Libellé, en-tête et synonymes d’un champ personnalisé actif entrent dans l’unicité D-I20 / D-I21 du type d’import avec ceux des champs fixes (400 `LIBELLE_EN_DOUBLE` / `SYNONYME_EN_DOUBLE`, message qui nomme le champ) ; les noms d’un champ inactif sont libérés (contrôlés à la réactivation). La réinitialisation D-I22 rétablit pour chaque champ personnalisé : en-tête = libellé, dans le modèle (s’il est actif), « Facultatif », position après les champs fixes dans l’ordre de création, synonymes supprimés ; elle ne supprime ni ne désactive aucun champ et ne touche à aucune valeur.
- **D-I35 — Données sensibles.** Pas d’interdiction automatique (un libellé ne prouve rien) : à la création, case obligatoire « Ce champ ne contient aucune donnée sensible » avec la liste des catégories exclues (santé, religion ou convictions, opinions politiques ou syndicales, origine raciale ou ethnique, vie sexuelle, données biométriques ou génétiques, condamnations, numéros de carte ou de compte bancaire, mots de passe) → sinon 400 `CONFIRMATION_OBLIGATOIRE` ; confirmation tracée au journal. Finalité obligatoire (D-I28). Point à valider par le juriste (loi organique 2004-63, INPDP, § 23).
- **D-I36 — Visibilité.** Réglage « Visible par le collaborateur » par champ, **non par défaut**. Un collaborateur ne reçoit de l’API que les valeurs des champs actifs visibles (absentes de la réponse sinon, pas seulement masquées). Le responsable / valideur D-H03 ne voit aucun champ personnalisé dans ce lot.
- **D-I37 — Droits.** Définitions : comme D-I24 (RH et ADMIN écrivent, DIRECTION lit). Valeurs d’une fiche : RH et ADMIN lisent et modifient, **jamais sur leur propre fiche** (403 `AUTO_MODIFICATION_INTERDITE`, même principe que D-H03 et D-S08.d ; à l’import, ligne de l’auteur qui changerait une valeur personnalisée → erreur de ligne `AUTO_MODIFICATION_INTERDITE`) ; DIRECTION lit (fiche, journal, filtre, export) ; collaborateur : ses propres valeurs visibles, par une API qui ne lit que le JWT ; responsable et collaborateur sur une autre fiche : 403. Valeurs d’un mouvement : celles de D-S12 (le collaborateur ne voit que les champs visibles).
- **D-I38 — Import.** Colonne reconnue comme un champ fixe ; valeur contrôlée par type (D-I29), erreur de ligne qui nomme l’en-tête réglé et la valeur ; **cellule vide n’efface rien** (D-I04 : une valeur s’efface sur la fiche) ; comparaison typée pour décider « Inchangée » (nombre par valeur, date par date, liste par code, texte après retrait des espaces de bord, à la casse près, D-I13.j) ; aperçu avant → après ; historique des imports avec le libellé du champ. Analyse figée (D-I25) : champ supprimé depuis l’analyse → valeur non enregistrée, avertissement sur la ligne ; champ ou valeur de liste désactivés depuis l’analyse → valeur enregistrée (paramétrage figé). **Soldes** : valeurs rangées sur le mouvement « Ajustement » (origine Import) créé par la ligne, dans la même transaction, **immuables** comme lui ; ligne « Inchangé » (y compris recalculée à la confirmation) → aucun mouvement, valeurs non enregistrées, avertissement « Solde inchangé : informations complémentaires non enregistrées ». L’ajustement manuel (D-S08) propose les mêmes champs, facultatifs. Jamais de valeur personnalisée sur une acquisition, un congé pris ou un recrédit.
- **D-I39 — Journal des valeurs.** Tout changement de valeur personnalisée d’une fiche (saisie, création manuelle, import) est journalisé : auteur (JWT), date, champ (libellé), avant → après formatés, origine (« Saisie sur la fiche », « Création de la fiche », « Import du jj/mm/aaaa par Prénom Nom ») ; ajout seul, 5 ans (C-L-02) ; lisible RH, ADMIN, DIRECTION ; pas de ligne si rien ne change. Les définitions sont journalisées dans le journal du paramétrage d’import (D-I23). Écriture concurrente des valeurs d’une fiche : version optimiste (409 `VALEURS_MODIFIEES_ENTRE_TEMPS`).
- **D-I40 — Liste, filtre, export.** Filtre de la liste des collaborateurs par champ actif, appliqué par le serveur et cohérent avec la pagination : Texte « contient » (sans casse ni accents), Nombre minimum / maximum, Date du / au (bornes incluses), Liste une ou plusieurs valeurs, « Renseigné » / « Vide » ; gardé dans l’URL. **Export CSV de la liste des collaborateurs (créé par ce lot)** : liste filtrée complète, `;`, UTF-8 avec BOM, colonnes fixes (matricule, prénom, nom, courriel, unité, poste, fonction, qualité, affectation, date de recrutement, statut, profil d’accès, famille métier, niveau de séniorité) puis champs personnalisés actifs dans l’ordre réglé de l’import, formats et libellés français (D-L01) ; RH, ADMIN, DIRECTION. Export des mouvements de solde : une colonne par champ `soldes` actif.
- **D-I41 — Injection de formule.** Les valeurs sont stockées telles quelles ; tout fichier produit (export CSV des collaborateurs et des mouvements, fichier des lignes en erreur) préfixe d’une apostrophe une valeur qui commence par `=`, `+`, `-`, `@`, tabulation ou retour chariot (D-I11, D-S15.h).

---

## 6. M01 — Demandes administratives

Trois types **distincts**. L’autorisation de sortie **n’est pas un congé** et **n’est pas déduite du solde**.

### 6.1 Workflow commun

<!-- HIÉRARCHIE / M01 — décision PO (D-H01) : 1 niveau manager nœud → RRH ; pas de remontée N+2 / Direction -->

```
Collaborateur soumet
        │
        ▼
  Manager nœud ACTIF ? ──non──► EN_VALIDATION_RRH
        │ oui (snapshot valideur_attendu)
        ▼
EN_VALIDATION_SUPERIEUR
        │
   Manager valide ──► EN_VALIDATION_RRH ──► RRH approuve ──► APPROUVEE
        │                                    │
        └── refuse (motif) ──► REFUSEE       └── refuse (motif) ──► REFUSEE

Demandeur peut ANNULER si statut = EN_VALIDATION_SUPERIEUR ou EN_VALIDATION_RRH
Congé APPROUVEE non commencé : ANNULATION après approbation par un RH / ADMIN autre que le demandeur, avec motif — D-S06.d
```

- Validation 1er niveau : **uniquement le manager ACTIF du nœud** d’affectation (droit = nœud, pas le seul JWT `RO`). Autre nœud / manager inactif → **403**.
- <!-- D-H03 (SCRUM-23 / SCRUM-24) --> **Personne ne valide sa propre demande.** Chacun passe à son responsable : collaborateur → chef de service → RRH ; chef de service → chef de département → RRH ; chef de département → directeur → RRH ; directeur → DG → RRH ; DG → RRH. Un RH / ADMIN ne traite pas l’étape RRH de sa propre demande : un **autre** RH / ADMIN le fait (sinon **403**). L’historique trace l’identité de l’approbateur RRH.
- **Pas** de validation successive le long de l’arbre (manager du parent, N+2, Direction). `DIRECTION` consulte le BO ; elle **n’est pas** valideur M01.
- Multi-niveaux configurable (ex. congé long → N+2) = **Cible** hors vague actuelle — gate expert RH (`docs/sirh_hierarchie_vague.md` story H4).
- Refus manager ou RRH : **motif obligatoire**.
- Historique d’actions horodaté (création, soumission RO, validation/refus, approbation RRH, annulation).
- Notification à chaque transition (demandeur, manager nœud, RH).

### 6.2 Congé (`CONGE`)

**Champs obligatoires** : `date_debut`, `date_fin`, `type_conge`.

**Catalogue fermé `type_conge`** (validation **serveur** — hors catalogue → **400**) :

| Code | Libellé typique | Pièce jointe |
|---|---|---|
| `ANNUEL` | Congé annuel | Non |
| `MALADIE` | Congé maladie | **Obligatoire** (certificat) |
| `MATERNITE` | Congé maternité | **Obligatoire** (certificat) |
| `SANS_SOLDE` | Congé sans solde | Non |
| `AUTRE` | Autre | Non |

**Règles**

- `date_fin` ≥ `date_debut`.
- `type_conge` ∈ catalogue ci-dessus (enum `TypeConge` dans `svc-referentiel-rh`).
- Pour `MALADIE` et `MATERNITE` : présence d’une PJ dans le contenu JSON — champ `certificat` non vide **ou** `pieces_jointes` non vide — sinon **422** (`CERTIFICAT_OBLIGATOIRE`). `AUTRE` n’exige pas de PJ.
- L’autorisation de sortie (§ 6.3) reste un type de demande **distinct** (≤ 2 h, SCRUM-40) et n’est pas un congé.
- Congé `ANNUEL` : décompté en jours ouvrés avec demi-journées et soumis au solde (§ 6.6, D-S01 à D-S14, besoin du 12/11/2026, **Cible**). Les autres types n’ont pas de solde.
- **Cible CDC (non toutes implémentées)** :
  - solde automatique (dépend de la paie) — *remplacé par le solde géré dans le SIRH, § 6.6 (12/11/2026)* ;
  - upload multipart / stockage S3 du certificat (aujourd’hui : référence dans le JSON) ;
  - délai minimum avant départ (ex. 48 h pour congé annuel) ;
  - génération PDF + archive S3 à l’approbation.

### 6.3 Autorisation de sortie (`AUTORISATION_SORTIE`)

Sortie courte, **maximum 2 heures** (retour testeurs du 29/10/2026, SCRUM-40 ; auparavant 4 h). **Ne consomme pas le solde de congés.**

**Champs obligatoires** : `date_jour`, `heure_debut`, `heure_fin`, `motif` (libre).

**Règles (client + serveur)**

- `heure_fin` > `heure_debut`.
- Durée ≤ **120 minutes** (2 h, constante serveur `DUREE_MAX_SORTIE_MINUTES`). Sinon rejet métier. (Le doc indiquait encore 240 min avant le 06/11/2026 : coquille corrigée, la règle livrée est 2 h. Tout libellé « max 4h » restant dans une appli est une anomalie, cf. M-25.)
- Indicateur de durée en temps réel sur le formulaire mobile.

### 6.4 Ordre de mission (`ORDRE_MISSION`)

**Champs obligatoires** : `lieu`, `date_debut`, `date_fin`, `motif`.

**Règles**

- `date_fin` ≥ `date_debut`.
- **Cible CDC** : coûts estimés, pièces jointes (invitations), PDF signé, archive S3.

### 6.5 Suivi

Le demandeur et la RH voient un suivi d’étapes (RO / RRH) et l’historique.  
Le RO a une file dédiée : demandes `EN_VALIDATION_SUPERIEUR` de son unité.

### 6.6 Solde de congé annuel (D-S01 à D-S14 — besoin de l’utilisateur du 12/11/2026, fiche `docs/jira/fiche_soldes_import.md`, **Cible** ; décisions de l’utilisateur du 12/11/2026 marquées « tranché », le reste = choix par défaut à confirmer client, § 23)

Besoin : « chaque collaborateur voit sur son téléphone son solde de congé, l’historique des mouvements (acquisitions, congés pris, ajustements) et l’historique de ses demandes ; le RH renseigne les soldes par import Excel ou à la main ; chaque ajustement est tracé (auteur, date, motif) ». Le SIRH tient le solde **en attendant la paie** (révise l’hypothèse 5, § 22) ; il ne calcule aucune indemnité.

- **D-S01 — Unité (tranché).** Le solde se compte en **jours ouvrés** : lundi à vendredi, hors jours fériés (D-S02). **Demi-journées autorisées** : la demande porte, en plus des dates, une « période du premier jour » (Journée entière / Après-midi) et une « période du dernier jour » (Journée entière / Matin) ; demande d’un seul jour : Journée entière, Matin ou Après-midi. Le solde et tout mouvement sont des multiples de **0,5 jour**, affichés avec la virgule (« 12,5 jours », D-L01.c).
  - a. Nombre de jours décomptés = jours ouvrés de `date_debut` à `date_fin` inclus, moins 0,5 si le premier jour est « Après-midi », moins 0,5 si le dernier jour est « Matin » (une seule demi-journée retirée pour une demande d’un jour).
  - b. Demi-journée posée sur un jour non ouvré → 400 `DEMI_JOURNEE_JOUR_NON_OUVRE`. Demande sans aucun jour ouvré (week-end, jours fériés seulement) → 422 `AUCUN_JOUR_OUVRE`. Période hors liste (premier jour « Matin », dernier jour « Après-midi », ou demande d’un jour avec deux périodes différentes) → 400 `CORPS_INVALIDE`.
  - c. Le nombre est calculé par le **serveur** (jamais pris du client), recalculé à chaque étape tant que la demande est en cours, puis **figé** à l’approbation (`jours_decomptes`). Un jour férié ajouté ou retiré après l’approbation ne change pas une demande approuvée (correction par ajustement D-S08).
  - d. Le mobile affiche, avant l’envoi, le nombre de jours ouvrés et le solde disponible après la demande (calcul fourni par le serveur, sans création).
- **D-S02 — Jours fériés (principe confirmé par l’utilisateur le 12/11/2026 ; dates de la liste initiale à vérifier).** Liste **réglable dans Paramètres** (domaine Demandes, référentiel « Jours fériés » : date, libellé, actif), écrite par RH et ADMIN, lue par DIRECTION et par les écrans de saisie ; une date ne figure qu’une fois (409 `JOUR_FERIE_EN_DOUBLE`) ; journal comme tout paramètre (D-R02) ; un jour férié se supprime ou se désactive librement, sans effet sur les demandes déjà approuvées (D-S01.c). Valeurs initiales proposées : fêtes civiles à date fixe de l’année en cours et de la suivante (1er janvier, 20 mars, 9 avril, 1er mai, 25 juillet, 13 août, 15 octobre, 17 décembre) ; **les fêtes religieuses (dates lunaires) sont saisies chaque année par la RH**. Seules les dates de la liste initiale restent **à faire vérifier par le client** (§ 23). Un jour férié tombant un samedi ou un dimanche n’a pas d’effet. S’applique au décompte des congés seulement : le pointage reste sans jours fériés (D-P11) dans ce lot.
- **D-S03 — Types concernés (tranché).** **Seul `ANNUEL`** (code système du référentiel des types de congé, D-R08) a un solde et est décompté. Les autres types, y compris ceux créés dans Paramètres, n’ont ni solde ni décompte ; les demi-journées ne sont proposées que pour `ANNUEL`. L’autorisation de sortie et l’ordre de mission ne touchent jamais le solde (§ 6.3).
- **D-S04 — Trois valeurs affichées.**
  - **Solde acquis** = somme des mouvements (D-S05) ; jamais négatif par défaut (autorisé si la société active le paramètre `solde_negatif_autorise`, éventuellement borné par `solde_min_autorise` ≤ 0, décision utilisateur du 21/12/2026).
  - **Réservé** = jours des demandes `ANNUEL` du collaborateur en `EN_VALIDATION_SUPERIEUR` ou `EN_VALIDATION_RRH`.
  - **Disponible** = acquis − réservé (peut être négatif seulement après un ajustement négatif, voir D-S08.c).
  Le collaborateur voit les trois ; « Solde » sans précision à l’écran = Disponible.
- **D-S05 — Mouvements.** Toute variation du solde acquis est un mouvement **immuable** : type, nombre signé (multiple de 0,5), solde acquis après le mouvement, date et heure, auteur (« Système (automatique) » ou Prénom Nom lu dans le JWT), motif, et selon le type la demande liée (numéro lisible `DEM-…`) ou le mois d’acquisition. Types (codes de comportement, libellés modifiables dans Paramètres, D-R01) : **Acquisition** (+), **Congé pris** (−, à l’approbation), **Recrédit d’annulation** (+), **Ajustement** (+ ou −, origine « Saisie manuelle » ou « Import »). Aucun mouvement n’est modifié ni supprimé : une erreur se corrige par un ajustement inverse. Depuis le 13/11/2026 (D-I38, Cible), un mouvement « Ajustement » (saisie ou import) peut porter les valeurs des **champs personnalisés du type `soldes`**, immuables comme lui, visibles dans l’historique des mouvements et leur export (le collaborateur ne voit que les champs marqués visibles). Conservation : 10 ans (C-L-01, donnée préparatoire à la paie).
- **D-S06 — Décompte et recrédit (tranché pour le principe).**
  - a. **Création** d’une demande `ANNUEL` : refusée si jours demandés > Disponible → 422 `SOLDE_INSUFFISANT` (message : jours demandés et solde disponible). Rien n’est débité.
  - b. **Validation par le responsable** et **approbation par la RH** : refusées si jours de la demande > **solde acquis** (sans retrancher les autres demandes en cours ; précision Q1 du 12/11/2026, la formule « acquis − réservé des autres » refusait toutes les demandes concurrentes) → 422 `SOLDE_INSUFFISANT`, statut inchangé (le valideur peut refuser la demande avec motif). Entre plusieurs demandes en cours, la première approuvée passe ; les suivantes reçoivent 422 si l’acquis restant ne suffit plus. Le refus et l’annulation d’une demande en cours libèrent le réservé, sans mouvement.
  - c. **Approbation finale** (statut `APPROUVEE`) : mouvement « Congé pris » de −`jours_decomptes` dans la **même transaction** que le changement de statut ; le solde acquis ne devient jamais négatif (verrou sur le solde du collaborateur contre deux approbations simultanées).
  - d. **Annulation après approbation** (nouveau, révise C-M01-04 pour les congés seulement ; **tranché par l’utilisateur le 12/11/2026**) : un congé `APPROUVEE` (tout type) dont `date_debut` est **postérieure à la date du jour** (Africa/Tunis) ne peut être annulé que par un **RH / ADMIN autre que le demandeur**, motif obligatoire (5 à 500 caractères), confirmation D-L03. Le **demandeur ne peut plus annuler** une demande approuvée → 403 (il garde l’annulation des demandes en cours de validation, inchangée) ; un RH / ADMIN sur son propre congé approuvé → 403 (un autre RH / ADMIN le fait, D-H03) ; responsable ou DIRECTION → 403. Congé commencé ou passé → 409 `CONGE_DEJA_COMMENCE` (interruption ou rappel de congé : correction par ajustement D-S08, hors périmètre). Statut → `ANNULEE`, historique « Annulée après approbation » avec l’acteur et le motif ; pour `ANNUEL`, mouvement « Recrédit d’annulation » de +`jours_decomptes` dans la même transaction. Notifications : **demandeur et valideur D-H03** de la demande (s’il y en a un). Annuler une demande déjà annulée ou refusée → 409 `DEMANDE_DEJA_DECIDEE`. Ordre de mission et autorisation de sortie approuvés : non annulables (inchangé).
  - e. **Chevauchement** : une demande `ANNUEL` qui recouvre, même d’une demi-journée, une autre demande de congé du même collaborateur en cours ou approuvée → 409 `CONGE_CHEVAUCHEMENT` (un matin et un après-midi du même jour ne se recouvrent pas).
  - f. Aucune anticipation : seul le solde déjà acquis compte (une demande pour août ne s’appuie pas sur les acquisitions à venir d’ici août).
  - g. **Demandes antérieures à la mise en service** (sans `jours_decomptes`) : approuvées ou annulées **sans contrôle de solde ni mouvement** ; la RH en tient compte dans le solde importé (D-S09). L’historique l’indique (« Demande antérieure aux soldes : non décomptée »).
- **D-S07 — Acquisition mensuelle (tranché pour le principe et le défaut).** Le **1er de chaque mois** (Africa/Tunis), +N jours à chaque collaborateur **`ACTIF`** dont la date de recrutement est vide ou ≤ ce 1er ; N = réglage « Jours acquis par mois » de Paramètres (domaine Demandes, D-R06), **0 à 5 par pas de 0,5, défaut 1,5** ; N = 0 suspend l’acquisition (aucun mouvement). Mouvement « Acquisition » du mois `AAAA-MM`, auteur « Système (automatique) ». **Idempotent** : au plus une acquisition par collaborateur et par mois (unicité en base) ; le traitement repasse chaque jour et rattrape, **dans le mois en cours seulement**, un collaborateur oublié (service arrêté le 1er, fiche réactivée) ; aucun rattrapage des mois passés ni des mois antérieurs à la mise en service. Pas de prorata pour une embauche en cours de mois (première acquisition le 1er suivant). Pas de notification au collaborateur.
  - a. **Éligibilité évaluée au 1er du mois** (précision Q2 du 12/11/2026) : la fiche **existait le 1er** (créée au plus tard ce jour-là, à la main ou par import), sa date de recrutement est vide ou ≤ ce 1er, et elle est `ACTIF` au moment du passage. Une fiche créée le 2 ou plus tard, même sans date de recrutement, attend le 1er suivant. Une fiche qui existait le 1er, archivée puis réactivée dans le mois, est rattrapée.
  - b. **Premier mois** : le traitement n’attribue rien pour le mois de la mise en service (D-S10) ; la date de début des acquisitions (1er du mois suivant la mise en service) est enregistrée au premier démarrage et visible dans Paramètres en lecture.
  - c. **N figé pour le mois** : N est lu au **premier passage du mois** et conservé pour tout le mois (rattrapages compris) ; N = 0 à ce premier passage → aucune acquisition pour ce mois, même si N est relevé ensuite ; un changement de N vaut à partir du mois suivant.
  - d. **Recette et exploitation** (besoin noté pour l’architecte) : horloge injectable dans le code (tests) ; déclenchement manuel du traitement pour un mois donné, réservé à l’exploitation (`/internal`, jeton interne, jamais routé par la gateway), soumis aux mêmes règles d’idempotence ; délai d’expiration des analyses d’import réglable par propriété en recette.
- **D-S08 — Ajustement manuel.** RH / ADMIN, depuis la fiche collaborateur (onglet « Congés ») ou la liste des soldes :
  - a. Saisie d’un **écart** (+ ou −, multiple de 0,5, non nul, valeur absolue ≤ 365) **ou** d’un **nouveau solde** (0 à 365, multiple de 0,5) converti en écart ; motif **obligatoire** 5 à 500 caractères (espaces de bord retirés avant comptage). Valeur invalide (non numérique, pas un multiple de 0,5, hors bornes, les deux modes ou aucun) → 400 `VALEUR_INVALIDE` ; motif absent ou hors longueur → 400 `MOTIF_OBLIGATOIRE` ; **écart 0** ou nouveau solde égal au solde actuel → 422 `AJUSTEMENT_NUL` (précision Q9). La **version du solde** est obligatoire dans la demande d’ajustement (absente → 400 `CORPS_INVALIDE`) ; elle change à chaque mouvement (acquisition, congé pris, recrédit, ajustement), pas quand seul le réservé change (précision Q24).
  - b. Solde acquis inférieur à la borne de la société (0 par défaut si `solde_negatif_autorise` est désactivé, ou `solde_min_autorise` s’il est renseigné) après ajustement → 422 `SOLDE_NEGATIF`.
  - c. Solde acquis restant inférieur au réservé : accepté, avec avertissement « Des demandes en cours dépassent le nouveau solde » (elles seront refusées à la validation, D-S06.b).
  - d. **Personne n’ajuste son propre solde** (RH / ADMIN compris) → 403 `AUTO_AJUSTEMENT_INTERDIT` (même principe que D-H03).
  - e. Contrôle de version : solde modifié entre l’affichage et l’envoi → 409 `SOLDE_MODIFIE_ENTRE_TEMPS`.
  - f. Collaborateur archivé : ajustement permis (solde de tout compte préparé pour la paie), pas d’acquisition.
  - g. Le collaborateur reçoit une notification temps réel « Votre solde de congé a été ajusté : +2 jours (solde : 14,5 jours) » avec le motif, conservée (D-NOT01), ouvrant l’écran du solde.
- **D-S09 — Import des soldes.** RH / ADMIN, depuis la liste des soldes, même mécanique que l’import des collaborateurs (D-I02, D-I03, D-I08, D-I11 : formats, 10 Mo, 5 000 lignes, reconnaissance des en-têtes, aperçu sans écriture, seules les lignes sans erreur importées, analyse expirée à 30 min) :
  - a. Colonnes : **matricule** (mêmes synonymes que D-I03) et **solde** (solde, solde conge, solde de conge, solde au, jours restants, reliquat, droit restant) ; colonne **motif** facultative (motif, commentaire, observation). Les autres colonnes sont ignorées et signalées. Depuis le 13/11/2026, en-têtes, synonymes, ordre du modèle et exigence du motif sont paramétrables (D-I14 à D-I26) ; matricule et solde restent toujours obligatoires.
  - b. La valeur est le **solde acquis cible (valeur absolue)** à la date de l’import : 0 à 365, multiple de 0,5, virgule ou point acceptés. Le serveur crée un mouvement « Ajustement » (origine « Import ») égal à **cible − solde acquis actuel** ; cible = solde actuel → ligne « Inchangée », aucun mouvement.
  - c. **Motif global obligatoire** saisi à l’écran (5 à 500 caractères, ex. « Reprise des soldes au 30/11/2026 ») ; la colonne motif, si elle est remplie, le remplace pour sa ligne.
  - d. Erreurs par ligne : `MATRICULE_OBLIGATOIRE`, `MATRICULE_INCONNU`, `MATRICULE_EN_DOUBLE_FICHIER`, `SOLDE_OBLIGATOIRE`, `SOLDE_INVALIDE` (non numérique, négatif, > 365, pas un multiple de 0,5 : « 2,3 » est refusé, jamais arrondi), `AUTO_AJUSTEMENT_INTERDIT` (matricule de l’auteur de l’import). Avertissements : collaborateur archivé ; cible inférieure au réservé (D-S08.c).
  - e. L’aperçu montre par ligne : matricule, nom, solde actuel, solde cible, écart, action (« Ajustement » / « Inchangé » / « Erreur »). Une notification par collaborateur dont le solde a changé (D-S08.g). Journal d’import (D-I10) avec le motif global.
  - f. Le solde importé est celui de l’instant de l’import : une acquisition passée après l’import s’y ajoute normalement ; importer un solde « au 30/11 » après l’acquisition du 01/12 revient à effacer cette acquisition (avertissement **global** affiché dans l’aperçu quand l’analyse a lieu du 1er au 5 du mois inclus, heure de Tunis ; précision Q25).
  - g. (précisions Q3, Q15, Q16 du 12/11/2026) « Solde au 30/11 » est reconnu par la règle de coupure de D-I03 (« solde au ») ; une colonne motif remplie hors 5–500 caractères → erreur de ligne `MOTIF_INVALIDE` (pas de repli silencieux), vide → motif global ; l’écart est **recalculé à la confirmation** (cible − solde acquis du moment : le mouvement et la notification portent l’écart réel ; ligne devenue égale → « Inchangé ») ; « lignes importables » = lignes « Ajustement » ; fichier sans aucun ajustement → confirmation impossible (422 `AUCUNE_LIGNE_IMPORTABLE`) ; colonne matricule ou solde absente → erreur de fichier (`COLONNE_MATRICULE_ABSENTE`, `COLONNE_SOLDE_ABSENTE`, D-I13.c). Les valeurs Excel issues d’une formule sont arrondies au millième avant le contrôle du multiple de 0,5 (2,5000000000000004 accepté).
- **D-S10 — Solde initial.** À la mise en service, tout collaborateur a un solde acquis de **0** (aucun mouvement) jusqu’à l’import ou la saisie de la RH ; la première acquisition automatique a lieu le 1er du mois qui suit la mise en service. Une fiche créée ensuite (à la main ou par import, D-I12) part de 0.
- **D-S11 — Plafond, report, expiration.** **Aucun** plafond de solde, report annuel ni expiration dans ce lot (le solde se cumule) ; règle légale ou conventionnelle de report à confirmer par le client et un juriste (§ 23).
- **D-S12 — Qui voit quoi** (identité toujours lue dans le JWT ; anti-IDOR) :
  - Collaborateur (tout profil, sur RH Connect) : **son** solde (acquis, réservé, disponible), **ses** mouvements (20 par page, plus récents d’abord, filtre par type), **ses** demandes M01 (toutes, filtres type et statut, jours décomptés affichés pour `ANNUEL`). Aucun paramètre de collaborateur accepté : l’API « mon solde » ne lit que le JWT.
  - Valideur d’une demande `ANNUEL` (responsable D-H03 sur mobile, RH à l’approbation) : sur le détail de **cette** demande, le disponible du demandeur et le solde après la demande. Pas de liste des soldes de l’équipe dans ce lot.
  - RH, ADMIN : liste des soldes de tous les collaborateurs (filtres intelligents des listes : nom, matricule, direction / département / service, statut ; tri par solde), fiche, mouvements, ajustement, import, export CSV.
  - DIRECTION : liste, fiche, mouvements et export **en lecture** ; ajustement et import → 403.
  - Tout autre accès au solde d’un tiers → 403 (collaborateur ou responsable), sans révéler l’existence de la fiche.
- **D-S13 — Collaborateur archivé.** Solde et mouvements conservés et lisibles par RH / ADMIN / DIRECTION ; plus d’acquisition ; ajustement permis (D-S08.f) ; réactivé, il reprend l’acquisition au 1er suivant (ou dans le mois en cours par rattrapage, D-S07), sans rattrapage des mois archivés.
- **D-S14 — Libellés.** À l’écran et dans les exports : « Solde disponible », « Solde acquis », « Réservé (demandes en cours) », types de mouvement en libellés, numéro `DEM-…` cliquable vers la demande, auteur « Prénom Nom » ou « Système (automatique) » ; aucun identifiant technique (D-L01). **Accord** (précision Q20) : « jour » au singulier quand la valeur absolue est inférieure à 2 (« 0,5 jour », « 1 jour », « 1,5 jour »), « jours » à partir de 2 (« 2 jours », « 12,5 jours ») ; signe moins typographique « − » devant un débit, « + » devant un crédit.
- **D-S15 — Précisions après la relecture du testeur (12/11/2026, Q1 à Q28 de `docs/jira/relecture_testeur_soldes_import.md` ; choix par défaut, § 23).**
  - a. (Q10) Champs de demi-journée envoyés pour un autre type qu’`ANNUEL` → 400 `CORPS_INVALIDE`. Le contrôle de chevauchement (D-S06.e) s’applique quand la **nouvelle** demande est `ANNUEL`, contre toute demande de congé (tout type) du même collaborateur en cours ou approuvée ; une demande d’un autre type occupe ses jours entiers ; les nouvelles demandes d’autres types ne sont pas contrôlées (inchangé). Les contrôles de corps (400) passent avant les règles (422) : demi-journée sur un samedi → 400 même si la demande n’a aucun jour ouvré.
  - b. (Q11) **Simulation** : 200 pour toute demande bien formée, avec jours décomptés, disponible, solde après et, s’il y a lieu, un blocage en libellé (solde insuffisant, aucun jour ouvré, chevauchement) ; 400 pour un corps mal formé (mêmes codes que la création) ; aucune écriture.
  - c. (Q12) Les champs « disponible du demandeur » et « solde après » d’une demande `ANNUEL` ne sont renvoyés **qu’au décideur de l’étape en cours** : le valideur attendu tant que la demande est `EN_VALIDATION_SUPERIEUR`, un RH / ADMIN autre que le demandeur tant qu’elle est `EN_VALIDATION_RRH`. Absents pour tout autre lecteur et après la décision (le demandeur voit son solde dans « Mon solde »). Notifications : une seule par compte, et l’auteur d’une action n’est jamais notifié de sa propre action (RH qui annule et qui serait aussi valideur D-H03 : non notifié).
  - d. (Q13) Le verrou du solde du collaborateur est pris aussi à la **création** et à la validation d’une demande `ANNUEL` : deux créations simultanées qui dépassent ensemble le disponible → une 201, l’autre 422 `SOLDE_INSUFFISANT`.
  - e. (Q14) Jours fériés : date unique (y compris contre un jour férié inactif), libellé **non unique** (fêtes de plusieurs jours), 2 à 80 caractères (sinon 400 `CORPS_INVALIDE`) ; année de l’année en cours − 1 à l’année en cours + 5 (sinon 400 `DATE_INVALIDE`) ; pas de mécanisme « utilisé » (suppression libre, D-S02). **Amorçage annuel** : les 8 fêtes civiles à date fixe d’une année sont créées une seule fois par année (année en cours et suivante au premier démarrage, puis l’année suivante chaque 1er janvier) ; une date supprimée par la RH n’est pas recréée.
  - f. (Q17) **Ordre des contrôles** des nouvelles API (soldes, annulation, imports, jours fériés) : 401 sans jeton, 403 rôle, 404 objet absent (ou 403 masqué là où l’existence ne doit pas être révélée), 403 conflit d’identité (`AUTO_AJUSTEMENT_INTERDIT`, son propre congé), 400 corps (`CORPS_INVALIDE`, `VALEUR_INVALIDE`, `MOTIF_OBLIGATOIRE`), 422 règle, 409 état. Motif d’annulation absent ou hors 5–500 → 400 `MOTIF_OBLIGATOIRE`.
  - g. (Q25) Liste des soldes : statut `ACTIF` filtré par défaut (filtre modifiable) ; « Dernier mouvement » = date, type en libellé et nombre signé (vide si aucun) ; 20 lignes par page par défaut, 100 au plus.
  - h. (Q26) Protection contre l’injection de formule (préfixe apostrophe devant `=`, `+`, `-`, `@`) dans **tous les fichiers produits par ce lot** : fichiers des erreurs d’import, export CSV des soldes et des mouvements. Les exports existants (heures sup, temps de travail…) : dette notée au § 23.
  - i. (Q27) Le 14 janvier ne figure pas dans la liste initiale (fête de la Révolution déplacée au 17 décembre en 2021 selon notre lecture) : à vérifier par le client avec le reste de D-S02.
  - j. (Q28) Une demande `ANNUEL` en cours créée avant la mise en service (sans jours décomptés) compte **0** dans le réservé (D-S06.g).

---

## 7. M02 — Documents administratifs

Demande **directe à la RH** (pas d’étape RO). File unique, **premier arrivé, premier servi (FIFO)**, avec SLA par type.

### 7.1 Types et SLA par défaut

| Type | SLA (heures) | Commentaire |
|---|---|---|
| Attestation de travail | 24 | PDF auto (cible template) |
| Attestation de salaire | 24 | Dépendra du module paie |
| Bulletin de paie | 48 | PDF sécurisé, historique 5 ans (cible) |
| Attestation CNSS | 48 | N° employeur |
| Feuille de pointage mensuelle | **1** | Génération automatique (cible) |
| Document interne | 96 | Motif libre |
| Autre | 120 | |

Les SLA sont **surchargeables** en configuration (`referentiel.evenements.document-sla-heures-par-type.*`).

### 7.2 Statuts

`EN_ATTENTE_FILE` → `EN_TRAITEMENT_RH` → `DISPONIBLE` | `REJETEE`

### 7.3 Règles FIFO

1. File unique chronologique (`cree_le`) : 1ʳᵉ demande = 1ʳᵉ traitée (C-M02-01).
2. Chemin normal : la RH prend **la prochaine** (`prendre-prochaine`) → statut `EN_TRAITEMENT_RH` → clôture **sans** justification.
3. Traiter une demande encore `EN_ATTENTE_FILE` **hors ordre** exige une **justification obligatoire** (`justification_derogation_fifo`) ; l’acteur RH est tracé ; alerte DRH possible.
4. Une demande déjà `EN_TRAITEMENT_RH` se clôture **sans** re-demander de dérogation (déjà prise en tête de file).
5. Sans justification hors ordre : **rejet métier** (pas de saut de file silencieux).
6. À la mise à disposition : référence livrable (URL PDF / S3).
7. Au refus : motif RH obligatoire.

Le collaborateur suit sa demande (étape + SLA restant).  
Voir aussi `docs/sirh_fifo_documents_vague.md`.

### 7.4 Restriction des demandes en double (D-F06 — recette UAT du 06/11/2026, choix par défaut à confirmer client)

Constat M-42 : l’appli mobile appelle `GET .../demandes-documents-administratifs/check-restriction` avant une attestation de travail, mais l’endpoint n’existe pas (400, traité comme un `{id}`) et l’appli autorise en cas d’erreur : **aucune règle de restriction n’est appliquée**. Aucune règle n’était écrite dans ce document ni dans `docs/sirh_fifo_documents_vague.md` ; le seul indice est le message de l’appli « Vous avez déjà une demande en cours ». Règle retenue par défaut, la plus simple :

- **D-F06.a** Un collaborateur ne peut pas avoir **deux demandes ouvertes du même type de document** (ouvertes = `EN_ATTENTE_FILE` ou `EN_TRAITEMENT_RH`). La règle vaut pour **tous les types** (pas seulement l’attestation de travail). Une demande `DISPONIBLE` ou `REJETEE` ne bloque pas ; aucun délai minimal entre deux demandes.
- **D-F06.b** Le **serveur** est le garde : `POST` d’une demande en double → **409 `DEMANDE_DOCUMENT_DEJA_EN_COURS`**, message « Vous avez déjà une demande de <type> en cours (déposée le jj/mm/aaaa). », rien n’est créé.
- **D-F06.c** Endpoint de pré-contrôle pour l’appli : `GET .../demandes-documents-administratifs/check-restriction?type_document=<code>` (identité lue dans le JWT, rôle `USER`) → 200 `{ "can_request": bool, "message": string|null }` ; type inconnu → 400. Il ne remplace pas le contrôle du `POST`.
- **D-F06.d** Côté mobile, un échec du pré-contrôle (réseau, 4xx, 5xx) **n’autorise pas** silencieusement : message « Vérification impossible, réessayez » et bouton Réessayer ; le `POST` reste de toute façon contrôlé par le serveur.

---

## 8. M03 — Notes de service / actualités

**Cible CDC**

- Publication par Direction ou RRH, pièces jointes S3.
- Push + WebSocket vers tous ou groupes ciblés.
- **Accusé de lecture obligatoire**.
- Archive searchable, versioning GED, indicateur lu / non lu pour la RH.

**État actuel** : pas de backend notes / GED. L’écran mobile « Actualités RH » affichait des **données fictives codées en dur** (auteurs, « J’aime », image externe) présentées comme réelles (M-93, recette UAT du 06/11/2026). **D-T02.a** : l’écran, sa tuile d’accueil et sa route sont **retirés** de RH Connect jusqu’au branchement d’un vrai backend M03 (choix le plus simple et honnête, à confirmer client). Aucune donnée fictive ne doit être présentée comme réelle dans l’appli.

---

## 9. M04 — Plaintes

### 9.1 Distinction critique

| Type | Auteur | Destinataires |
|---|---|---|
| **INTERNE** | Collaborateur | RH uniquement |
| **EXTERNE** (communauté / usagers) | RO / RH / Technique | RH **et** (cible) Services techniques + Direction Environnement & Social |

### 9.2 Cycle de vie (transitions unidirectionnelles)

```
NOUVEAU → EN_ANALYSE → EN_TRAITEMENT → RESOLU → FERME
```

- Fermeture automatique **cible** : 30 jours sans contestation après `RESOLU`.
- Numéro de ticket lisible : `PLT-YYYYMM-XXXX`.
- Pièces jointes (photos, vidéos, audio) — URLs.
- Champ `transcription_audio` prévu (Whisper) — moteur IA **non livré**.
- Journal d’actions : qui a changé le statut, quand, commentaire.
- RO : action `valider-ro` sur une plainte externe.
- RH : changement de statut + commentaire.

---

## 10. M05 — Formations

### 10.1 Demande de formation (livré)

**Origine** : `CHEF_DEPARTEMENT` ou `RESPONSABLE_OPERATIONNEL` (pas le collaborateur lambda comme demandeur d’origine métier — le demandeur connecté est toutefois un collaborateur).

**Cible de la formation** :

- `UNITE` — une unité organisationnelle ;
- `COLLABORATEURS` — liste nominative.

**Champs** : type, organisme, durée (heures), coût estimé, objectifs pédagogiques, justification, dates souhaitées.

**Workflow**

```
Création → EN_VALIDATION_RRH
              │
              ├── RH intègre au plan → INTEGREE_PLAN
              ├── RH refuse (motif)  → REFUSEE
              └── Demandeur annule   → ANNULEE
```

Le collaborateur voit :

- ses demandes ;
- les formations **où il est cible** ;
- (RO) les demandes de son périmètre.

Historique de workflow conservé.

### 10.2 Évaluations à chaud / à froid (cible, non livrées comme module autonome)

| Évaluation | Déclenchement | Objet |
|---|---|---|
| **À chaud** | J+1 après fin de session (scheduler) | Contenu, formateur, logistique, NPS ; relance J+3 si non répondu |
| **À froid** | M+3 | Impact réel au poste ; comparaison chaud / froid au dashboard RH |

Les formations recommandées depuis une évaluation annuelle (M07) doivent **alimenter automatiquement** M05 (cible).

---

## 11. M06 — Besoins en personnel (cible)

- Formulaire chef de service : poste, profil, date souhaitée, justification.
- Workflow : chef → direction → RH → plan de recrutement.
- Passe-relais vers M10 (publication de poste / ATS).

**Non implémenté** dans le code actuel.

---

## 12. M07 — Évaluations de performance

Module le plus riche du produit actuel. Deux familles, unifiées par **campagnes** et **templates**.

**Vague produit (août 2026)** — coordination PO : [`docs/sirh_evaluations_vague.md`](sirh_evaluations_vague.md). Objectif : industrialiser le matching **famille métier × niveau**, fiabiliser **notification + rubrique mobile** à l’activation, clarifier l’UX (sans changer le scoring ni rouvrir le RBAC story 5). État module carte : **Livré** ; sous-écarts de la vague = améliorations, pas un retour en *Cible*.

### 12.1 Types

| Type campagne | Usage | Statut produit |
|---|---|---|
| `SEMESTRIELLE` | Bilan à mi-parcours (S1 / S2) | **Must / Livré** |
| `ANNUELLE` | Bilan compétences + objectifs N / N+1 | **Must / Livré** |
| `TRIMESTRIELLE` | Cycles courts, une par trimestre | **Livré** (D-E02, SCRUM-41 — révise D-E01) |

### 12.2 Campagne (RH)

Statuts : `PLANIFIEE` → `ACTIVE` → `TERMINEE` | `ANNULEE`.

Une campagne porte :

- période : `annee`, **mois de lancement libre** (1 à 12), **jour de commencement** (vide → **le 20**), et
  **date de fin = date de commencement + durée** (D-E02, SCRUM-41) ;
- durée en jours : **paramètre société** (défaut **20 jours**, réglable par la RH : 10, 20, 30 = 1 mois…),
  pré-remplie à la création et **modifiable par campagne** (1 à 120 jours) ;
- unicité : une seule campagne `PLANIFIEE` / `ACTIVE` du même type par période (année, semestre ou trimestre) ;
- **template général** (questions périodiques communes) ;
- **template technique / compétences** (optionnel ; fallback campagne si pas de résolution individuelle).

Une évaluation n’est créée que si la campagne est **ACTIVE**. Une seule évaluation par couple (campagne, collaborateur).

**Lancement automatique (D-E03, SCRUM-42)** : une tâche planifiée (cron configurable, défaut toutes les 15 min) active
chaque campagne `PLANIFIEE` à sa **date de commencement** — évaluations créées pour tous les collaborateurs actifs,
visibles aussitôt sur le mobile, notification « Votre évaluation est ouverte ». Campagne non prête (template général
manquant) → reste planifiée, RH notifiés. À la **date de fin**, la campagne passe `TERMINEE`. L'activation manuelle
par la RH reste possible.  
**D-E11 — Pas d’activation avant la date de commencement (recette UAT du 06/11/2026, EVA-1, choix par défaut à confirmer client).** Le code permettait d’activer à la main une campagne `PLANIFIEE` dont la date de commencement est future (constat : « Campagne annuelle 2026 » `ACTIVE` avec une période commençant le 01/12/2026). Désormais l’activation manuelle n’est possible qu’à partir de la date de commencement (Africa/Tunis, jour compris) : avant → **422 `CAMPAGNE_NON_COMMENCEE`** (« La campagne commence le jj/mm/aaaa »), rien n’est créé. Pour lancer plus tôt, la RH crée la campagne avec la bonne date. Affichage : une campagne `PLANIFIEE` est présentée « Planifiée · lancement le jj/mm/aaaa » ; « Active » n’est affiché que pour le statut `ACTIVE`. Les campagnes déjà actives ne sont pas modifiées par le code (assainissement des données de démo : fiche lot 0).  
**Vague** : à l’activation / création, notification collaborateur (NOTIF) + rubrique Évaluations visible sur mobile tant qu’une évaluation non archivée existe.

### 12.3 Templates (constructeur RH)

- Types : `GENERIC` (périodique / standard), `TECHNICAL` (compétences / métier), `DRAFT`.
- Cycle de vie template : `DRAFT` → `PUBLISHED` → `ARCHIVED`.
- Questions ordonnées, obligatoire ou non, sections, poids.
- Types de question : texte, paragraphe, QCM, cases, note 1–5, échelle, date, nombre.
- Template technique ciblable par **`famille_metier`** (catalogue RH) × **`niveau_seniorite`** (`JUNIOR`, `CONFIRME` / `CONFIRMED`, `SENIOR`, `TEAM_LEAD`…) — **pas** par `profil_acces`.
- Fiche collaborateur : renseigner `famille_metier` + `niveau_seniorite` (snapshot figé sur l’évaluation à la création — vague E2/E4).
- Résolution : famille+niveau > famille seule > template technique de campagne > GENERIC seul (+ alerte RH si profil incomplet).
- *Écart code actuel* : résolution encore formulée « rôle métier + niveau » / params — à aligner sur la clé produit ci-dessus dans la vague.
- **D-E13 — Couverture des templates techniques et profil incomplet (recette UAT du 06/11/2026, EVA-6 / EVA-8 / COL-4, choix par défaut à confirmer client).**
  - a. Un template technique manquant pour une famille × niveau **ne bloque pas** l’activation (la résolution ci-dessus se replie sur le template technique de campagne puis sur le GENERIC seul). En revanche la RH est **prévenue** : le résultat d’activation et la carte de la campagne indiquent « N évaluations sans questionnaire technique » (évaluations créées sans template `TECHNICAL`) ; N = 0 → rien n’est affiché.
  - b. Le badge « Profil métier incomplet » d’une évaluation reflète le **snapshot** famille / niveau pris à la création (règle inchangée) : compléter la fiche ensuite ne modifie pas une évaluation existante. Le badge porte une explication (« Famille ou niveau non renseigné sur la fiche au lancement de la campagne ») et, pour RH / ADMIN, un lien vers la fiche du collaborateur.
  - c. La liste Collaborateurs permet de filtrer les fiches **actives** sans famille ou sans niveau (« Profil métier à compléter ») et affiche leur nombre. Aucun blocage de saisie (la famille reste facultative à la création).
  - d. Les templates techniques par famille × niveau sont un **contenu fourni par le client** ; le produit n’en invente pas. Pour la démonstration, un template technique transverse est publié et choisi comme template technique de campagne (fiche lot 0, données).

### 12.4 Parcours collaborateur / manager (mobile)

Deux étapes séquentielles :

1. **Évaluation générale** — le collaborateur répond d’abord ; le manager ne peut noter une question que si le collaborateur a déjà répondu.
2. Passage à l’étape **technique** : toutes les questions générales **obligatoires** doivent être répondues.
3. **Évaluation compétences** — auto-évaluation (`SkillLevel`) puis notation manager.

Niveaux de compétence : `DEBUTANT` (1) → `SUPERVISE` / `INTERMEDIAIRE` (2) → `AUTONOME` (3) → `AVANCE` (4) → `EXPERT` (5).

**Validation croisée**

| État | Signification |
|---|---|
| `EN_ATTENTE_VALIDATION_CROISEE` | En cours de saisie |
| `VALIDEE_COLLABORATEUR` | Le collaborateur a validé |
| `VALIDEE_SUPERIEUR` | Le manager a validé |
| `VALIDEE` | Les deux ont validé |
| `ARCHIVEE` | Clôturée |

**D-E15 — Ce que le collaborateur voit de la notation du responsable (recette UAT du 06/11/2026, M-71, lot 2, choix par défaut à confirmer client).** Avant le statut `VALIDEE`, le collaborateur ne voit que ses propres réponses et notes (les notes du responsable sont absentes de la réponse, pas mises à zéro) et un message d’attente adapté au statut. Au statut `VALIDEE`, il voit les notes du responsable par question en face des siennes, le score consolidé et l’appréciation. L’alerte d’écart ne lui est jamais montrée (D-E09). Le responsable voit les deux séries de notes (inchangé).

### 12.5 Scoring et alertes

- Notes sur 5 ; score consolidé **sur 20**.
- Score final si notes manager présentes : **70 % manager + 30 % auto-évaluation** (pondération des questions).
- Grille d’appréciation :

| Score /20 | Appréciation |
|---|---|
| ≤ 7 | Insuffisant |
| ≤ 10 | À améliorer |
| ≤ 14 | Satisfaisant |
| ≤ 17 | Positif |
| > 17 | Excellent |

- **Codage couleur** (seuil d’insuffisance configurable, défaut note &lt; 3) :
  - **Vert** : toutes notes à 5, ou moins de 2 critères sous le seuil ;
  - **Orange** : **2** critères sous le seuil → alerte RH ;
  - **Rouge** : **≥ 3** critères insuffisants → **plan d’action obligatoire + escalade DG**.
- Matrice d’écarts self / manager : `ALIGNED` / `MODERATE` / `HIGH` / `CRITICAL`.
- Forces (notes ≥ 4), axes d’amélioration (≤ 2), recommandations automatiques.
- **D-E12 — Un seul vocabulaire par notion (recette UAT du 06/11/2026, EVA-9, choix par défaut à confirmer client).** Deux notions distinctes coexistent et ne doivent plus partager les mots « orange / rouge / alerte » :
  - a. **Alerte d’écart** (D-E04, compétences techniques collaborateur / RO) : libellés **« Aligné / Alerte / Critique / Urgente »** partout (onglet Alertes, détail, Suivi & scores, notifications), conformément au renommage du 05/11/2026 ; codes `ORANGE` / `ROUGE` / `URGENTE` inchangés.
  - b. **Codage couleur** de C-M07-04 (critères sous le seuil) : affiché **« Conforme »** (ex-Vert), **« Vigilance »** (ex-Orange, 2 critères), **« Plan d’action requis »** (ex-Rouge, ≥ 3 critères) ; codes `VERT` / `ORANGE` / `ROUGE` inchangés. Calculé seulement sur les évaluations ayant au moins une note du responsable ; sinon « Non évaluée ».
  - c. Les cartes de Suivi & scores « Alertes orange / Alertes rouge » sont remplacées par : « Alertes d’écart ouvertes » = alertes `OUVERTE` ou `EN_COURS` de la campagne sélectionnée (toutes campagnes si aucune), avec le détail Alerte / Critique / Urgente, un clic ouvrant l’onglet Alertes filtré ; et « Vigilance » / « Plan d’action requis » (comptage b). Une alerte Urgente ouverte n’affiche donc jamais « 0 ».
- **D-E14 — Pas de score sans note (recette UAT du 06/11/2026, EVA-10, choix par défaut).** Tant qu’une évaluation n’a **aucune** note (ni collaborateur ni responsable), le panneau « Analyser » n’affiche ni score (pas de « 0/5 », « 0 % »), ni forces / axes, ni recommandation : seulement « Aucune note pour le moment ». Avec des notes du collaborateur seulement : score d’auto-évaluation affiché, score consolidé et recommandation masqués jusqu’à la première note du responsable. Libellés accentués (« évolution »).

**Cible CDC restante** (hors vague évaluations Must) : export PDF + archive S3 ; bascule auto des formations recommandées vers M05 ; évaluations formation chaud/froid (M05).

**Qui note** : collaborateur (auto) + manager / responsable ACTIF du nœud d’affectation (notation croisée). RH administre campagnes / templates et suit les alertes couleur — **pas** de 3ᵉ note RH en Must (Could).

### 12.5 bis Alertes d’écart auto-évaluation / responsable — demande client du 04/11/2026 (D-E04 à D-E10 — **Cible**, fiche `docs/jira/fiche_M07_alertes_ecart.md`, SCRUM-53 à 55 + ticket validation RO)

Objet distinct de l’alerte couleur ci-dessus (C-M07-04, critères insuffisants), qui n’est pas modifiée. Périmètre, moment, granularité, visibilité, validation RO sur mobile et absence d’e-mail **tranchés par le client le 04/11/2026** ; les autres choix sont des **décisions par défaut, modifiables** (Q-C à Q-H de la relecture testeur `docs/jira/relecture_testeur_M07_alertes_ecart.md`).

« RO » = responsable évaluateur enregistré sur l’évaluation (`superieur_compte_id`, snapshot).

- **D-E04 — Source, calcul et niveaux.** Source (décision technique B1, champ exact confirmé par l’architecte) : `evaluation_answer` des questions du template **`TECHNICAL`** de l’évaluation, étoiles 1–5 du collaborateur (`note_collaborateur` / `note_attribuee`) et du RO (`note_manager`). `skill_answer` / `SkillLevel` n’est **pas** une source (voie héritée vide, dette § 23). Compétence dont une note manque : ignorée. Écart = |étoiles RO − étoiles collaborateur| (0 à 4). 0–1 : pas d’alerte ; 2 : **ORANGE** ; 3 : **ROUGE** ; 4 (5 contre 1, dans un sens ou l’autre) : **URGENTE** (affichée rouge + « Urgente », toujours en tête de liste). Questions des templates `GENERIC` : **exclues (tranché par le client le 04/11/2026)**. *Les seuils 2 / 3 / 4 et les libellés des niveaux deviennent paramétrables (D-R04, lot 3 UAT, Cible) ; valeurs initiales inchangées.*
- **D-E05 — Sens.** `RO_INFERIEUR` : « Note du responsable plus basse : manque d’effort ou surestimation, à clarifier » (le collaborateur surestime-t-il son niveau, ou le responsable ne suit-il pas assez son travail ?). `RO_SUPERIEUR` : « Note du responsable plus haute : incohérence, à clarifier » (le collaborateur sous-estime-t-il son travail, ou le responsable a-t-il gonflé la note ?). Lignes dans les deux sens → « Écarts dans les deux sens ».
- **D-E06 — Moment et granularité.**
  - a. Détection à la **validation de l’évaluation par le RO** (D-E10, tranché par le client le 04/11/2026), dans la même transaction ; une panne Kafka n’annule pas la validation (alerte en base, notification tentée après) ; rien avant.
  - b. **Une alerte par évaluation** (tranché par le client le 04/11/2026, contrainte d’unicité), une ligne par compétence en écart ≥ 2 ; niveau = le plus haut des lignes (ORANGE < ROUGE < URGENTE) ; aucune ligne → pas d’alerte.
  - c. Après la validation du RO, tout enregistrement d’une note technique (collaborateur ou RO) recalcule l’alerte : étoiles à la détection conservées, étoiles actuelles mises à jour, indicateur « Notes modifiées après détection ». Jamais de suppression automatique. Pas d’alerte existante et écart ≥ 2 apparu → alerte créée (Q-C, décision par défaut, modifiable).
  - d. Hausse de niveau : `TRAITEE` → `OUVERTE` ; `EN_COURS` reste `EN_COURS` (Q-E, décision par défaut, modifiable) ; baisse ou maintien : statut inchangé.
  - e. Revalidation sans 2e alerte ni notification. Pas de calcul rétroactif (décision par défaut, modifiable). Enums stockés (niveau, statut, sens, conclusion) : CHECK recréées par un runner.
- **D-E07 — Notification.** Temps réel (WebSocket) **uniquement, aucun e-mail, même pour l’URGENTE (tranché par le client le 04/11/2026)**. Un message **par compte RH** (comptes lus par `/internal/users/by-role?role=RH`, pas le destinataire littéral `RH`), sauf le collaborateur évalué et le RO évaluateur (comptes de l’évaluation, repli fiche) ; repli ADMIN si aucun RH restant ; ni RH ni ADMIN → alerte créée + log (décision par défaut, modifiable). Envoi à la création puis seulement si le niveau dépasse le niveau maximal déjà notifié (Q-D, décision par défaut, modifiable). Titre « Alerte d’écart d’évaluation — Alerte | Critique | Urgente » ; la notification porte l’identifiant de l’alerte. Collaborateur et RO non notifiés (tranché par le client le 04/11/2026).
- **D-E08 — Traitement RH.** Statuts `OUVERTE` → `EN_COURS` → `TRAITEE` (ou `OUVERTE` → `TRAITEE`) ; conflit d’état → 409 `ALERTE_ETAT_INVALIDE`. Clôture : conclusion obligatoire (`MANQUE_EFFORT`, `SURESTIMATION_COLLABORATEUR`, `SUIVI_INSUFFISANT_RO`, `SOUS_ESTIMATION_COLLABORATEUR`, `NOTE_GONFLEE_RO`, `ECART_JUSTIFIE`, `AUTRE`) + commentaire 10–1000 caractères (pas que des espaces). La RH ne change ni les étoiles, ni le score, ni le statut de l’évaluation. Pas de convocation automatique. Décisions par défaut, modifiables :
  - tri avant pagination : non closes avant `TRAITEE`, URGENTE > ROUGE > ORANGE, date de détection croissante, identifiant croissant ;
  - filtres `statut`, `niveau`, `campagneId`, `uniteId` (unité **exacte** du collaborateur, Q-F) ; `taille` défaut 20, max 100, au-delà 400 (Q-G) ; filtre inconnu 400 ; liste vide 200 ;
  - historique : auteur (JWT, « SYSTEME » pour création et réouverture automatiques), date UTC, statuts avant / après, conclusion, commentaire ; chronologique, non modifiable, 5 ans (C-L-02) ;
  - **personne ne traite une alerte qui le concerne** : compte = collaborateur ou RO de l’évaluation (repli fiche) → 403 avant tout contrôle d’état, lecture permise ; champ `peutTraiter` calculé par le serveur ;
  - précédence des erreurs (Q-H) : 401 > 403 rôle > 404 > 403 conflit d’intérêts > 400 validation > 409 état.
- **D-E09 — Droits et affichage.** Lecture : RH, ADMIN, DIRECTION (lecture seule) ; collaborateur, RO, RESPONSABLE → 403 (tranché par le client le 04/11/2026). Actions : RH, ADMIN. Dans le détail web d’une évaluation, le niveau d’écart des compétences techniques est calculé par le serveur et affiché « Aligné / Alerte / Critique / Urgente » (libellés renommés le 05/11/2026 à la demande du client ; codes `ORANGE` / `ROUGE` inchangés) (au lieu de `HIGH` / `CRITICAL`, qui reste pour les questions générales).
- **D-E10 — Validation de l’évaluation par le RO (tranché par le client le 04/11/2026).** Aujourd’hui `validerParManager` n’est appelée par aucun contrôleur. Ajout d’un bouton « Valider l’évaluation » dans RH Connect pour le RO de l’évaluation (quel que soit son profil), actif seulement si le collaborateur a validé **et** que toutes les questions du template `TECHNICAL` ont une note RO. Endpoint dédié, identité lue dans le JWT : 401 sans jeton ; 404 évaluation inexistante ; 403 appelant ≠ RO de l’évaluation (RH et ADMIN compris) ; 409 `COLLABORATEUR_NON_VALIDE` ; 422 `COMPETENCES_NON_NOTEES` (liste) ; précédence 401 > 404 > 403 > 409 > 422. Effet : statut `VALIDEE`, détection D-E06, score et couleur existante inchangés. Décisions par défaut, modifiables : 2e appel → 200 sans effet (bouton masqué sur mobile) ; évaluation sans template technique validable, sans alerte ; pas de notification au collaborateur.

Réponses du client du 04/11/2026 : Q1 compétences techniques seules ; Q2 à la validation du RO ; Q3 une alerte par évaluation ; Q4 ni le collaborateur ni le RO ne voient l’alerte (RH traite, DIRECTION lit) ; validation RO par bouton mobile ; aucun e-mail.

---

## 13. M08 — EPI (cible)

Catalogue HSE (nom, catégorie, taille, stock, péremption, fournisseur).  
Alertes stock bas et péremption &lt; 30 jours.

Workflow d’attribution :

1. Chef de service : demande groupée (type, quantité, justification, priorité).
2. HSE valide (partiel / total), date de livraison.
3. Remise physique + signature numérique du bénéficiaire.
4. PDF de reçu, MAJ stock, archive S3.

Traçabilité complète + reporting mensuel stock. **Aucun service `svc-epi` dans le monorepo actuel.**

---

## 14. M09 — Pointage digital

**État** : **Partiel → Livré (sous-périmètre QR + géofence)** pour la vague Must. Face / TOTP 5 min / HMAC d’intégrité payload CDC restent **Cible**.

Docs de vague : `docs/sirh_pointage_qr_vague.md`, `docs/adr/ADR-M09-pointage-qr-gps.md`, `docs/sirh_pointage_qr_spec.md`, `docs/sirh_pointage_qr_ux.md`.

### 14.1 Principe opérationnel (vague Must — recette)

Pointage **QR + GPS** (pas de face en Must) :

1. RH/ADMIN génère un QR **semi-statique** (validité **90 j**, signé HMAC) depuis la Plateforme RH ; bouton **« Télécharger code QR »** toujours visible ; alerte **J-30**.
2. RH/ADMIN pose / modifie l’**emplacement GPS** du site (mobile sur place).
3. Collaborateur scanne le QR, envoie sa position GPS ; le serveur calcule Haversine et n’accepte que si **≤ 50 m** du site, QR actif et site actif.
4. Types `ENTREE` / `SORTIE` ; horodatage de vérité = serveur ; rejets persistés (`REJETE_HORS_ZONE`, `REJETE_QR_*`, etc.).

Service : **`svc-presence`** (`presence_db`), routes gateway `/api/rh/v1/.../presence/**`.

### 14.1 bis Décisions client du 27/10/2026 (D-P01 à D-P05 — SCRUM-35 à SCRUM-39)

QR **papier et écran**, sites **intérieurs et extérieurs** ; la distance de 10 m n'est pas une exigence ; un rejet de bonne foi est rattrapé par un **pointage manuel validé par le responsable**.

| ID | Décision |
|---|---|
| **D-P01** (SCRUM-35, amendé D-P37) | Chaque site a un **type de lieu** : `EXTERIEUR` (rayon par défaut **20 m**) ou `INTERIEUR` (**50 m**) ; rayon modifiable par le RH entre **5 et 100 m** (ex. 5 m ou 30 m). Au pointage, la **précision GPS est obligatoire** et doit être **≤ rayon** (`REJETE_PRECISION_GPS`) ; une **position simulée** (appli de faux GPS détectée par l'OS) est refusée (`REJETE_POSITION_SIMULEE`). |
| **D-P02** (SCRUM-36) | Le mobile remonte l'indicateur « position simulée » (Android `isMock`, iOS `isSimulatedBySoftware`). Écran **test terrain** RH/ADMIN : distance, précision, rayon et verdict en direct. |
| **D-P03** (SCRUM-37) | La pose de l'emplacement du site fait une **moyenne de mesures (~15 s)** pondérée par la précision ; précision exigée **≤ 10 m extérieur / ≤ 25 m intérieur** ; la précision d'ancrage est enregistrée. |
| **D-P04** (SCRUM-38) | Après un rejet, le collaborateur peut **demander un pointage manuel** (justification obligatoire). Valideur = règle **D-H03** ; personne ne valide sa propre demande. Validé → statut **`VALIDE_MANUEL`**. Alerte RH au-delà de **3 pointages manuels par mois** (configurable). *Restreint par D-P21 à D-P26 (10/11/2026, § 14.2 octies) : refus rattrapables limités, plafond de distance 300 m, heure figée, délais de demande et de décision, signaux de vigilance au valideur.* |
| **D-P05** (SCRUM-39) | Mode QR par site : **`PAPIER`** (statique 90 j) ou **`ECRAN`** (borne web plein écran, QR **renouvelé toutes les 30 s**, signé HMAC, tolérance ± 1 fenêtre). Un QR d'un mode n'est pas accepté sur un site de l'autre mode. |

### 14.2 Principe cible CDC (anti-fraude complète)

Vision longue : deux étapes séquentielles **QR dynamique (TOTP ~ 5 min) + GPS** puis **reconnaissance faciale on-device** (liveness, seuil similarité défaut **92 %**, mini **80 %**). Seul le score part au serveur, **pas la photo**. Si une étape échoue → **REJET**.

### 14.2 bis Vague reconnaissance faciale — décisions client du 30/10/2026 (D-P06 à D-P10 — **Livré le 30/10/2026, réglage INACTIVE par défaut**)

Besoin (Khaled, 30/10/2026) : dès la première connexion, enrôler le visage du collaborateur ; au pointage, valider seulement après avoir vérifié que c’est bien lui qui tient le téléphone. La comparaison tourne **sur l’appareil** ; le serveur ne reçoit qu’un **score** et le résultat du contrôle du vivant, jamais d’image ni de vecteur facial (C-L-04). Face ID / empreinte de l’OS (`local_auth`) **ne conviennent pas** (ils prouvent le propriétaire du téléphone, pas le collaborateur, et acceptent le code PIN). Flutter web : étape non disponible (recette web avec le réglage INACTIVE).

| ID | Décision |
|---|---|
| **D-P06** | **Activation** : réglage société `verification_faciale` = `ACTIVE` / `INACTIVE` + **date de mise en service**, modifiable par RH / ADMIN ; **INACTIVE par défaut**. S’applique à **tous les collaborateurs et tous les sites**. Tant qu’INACTIVE, le pointage suit C-M09-01 sans changement. Activation subordonnée à C-L-07. |
| **D-P07** | **Consentement et enrôlement** : (1) réglage ACTIVE et aucune décision enregistrée → à la connexion, écran de consentement (finalité = contrôle de présence uniquement, durée de conservation, aucune photo transmise, droit de retrait, solution sans biométrie, **version du texte**) avant l’accueil. (2) **Accepter** → contrôle du vivant (D-P09) + 3 prises de face → vecteur chiffré dans le stockage sécurisé de l’appareil (Keystore / Keychain) ; le serveur enregistre seulement compte, fiche, `device_id`, statut, version du consentement, horodatage. (3) **Refuser** → statut `REFUSE`, pointage QR + GPS (D-P10.4) ; l’écran ne revient pas. (4) Statuts : `NON_ENROLE`, `ENROLE`, `REFUSE`, `REVOQUE`, `A_REENROLER` ; **un seul appareil enrôlé actif** par collaborateur. (5) Retrait du consentement à tout moment depuis le profil → vecteur effacé, statut `REVOQUE`. (6) **Premier enrôlement libre** ; **tout ré-enrôlement** (changement de `device_id`, réinstallation, réinitialisation RH, nouveau consentement après retrait) passe par `A_REENROLER` (sur **demande explicite** du collaborateur, D-P07.c) et exige un **déblocage RH** sur la Plateforme RH (collaborateur et responsable notifiés, action auditée) ; en attendant, pointage manuel D-P04. L’identité est toujours résolue depuis le JWT. |
| **D-P08** | **Vérification au pointage** : QR → GPS → contrôle du vivant + comparaison sur l’appareil → envoi du score (0–100), du résultat du vivant et du `device_id`. `VALIDE` seulement si QR / GPS / site valides **et** vivant réussi **et** score ≥ seuil **et** `device_id` = appareil enrôlé. Seuil **92 %** par défaut, réglable par RH / ADMIN entre **80 et 99 %** (hors plage → 400). Nouveaux rejets : `REJETE_VISAGE_NON_RECONNU` (score < seuil), `REJETE_VIVACITE` (vivant échoué), `REJETE_VERIFICATION_FACIALE_ABSENTE` (collaborateur `ENROLE` sans preuve, ou autre appareil). Toute tentative échouée est transmise et persistée. Le score est stocké avec le pointage. |
| **D-P09** | **Contrôle du vivant** : **2 défis tirés au hasard** parmi « cligner des yeux », « tourner la tête à gauche », « tourner la tête à droite » ; **10 s maximum** au total ; à l’enrôlement et à chaque pointage. |
| **D-P10** | **Échecs et repli** : (1) **3 échecs faciaux consécutifs** (non reconnu ou vivant échoué) → pointage mobile **bloqué 15 min** (409 `POINTAGE_BLOQUE_VISAGE` + heure de fin) ; un pointage réussi remet le compteur à zéro. (2) Au 3ᵉ échec, alerte au **responsable D-H03** (adressée au compte). (3) La demande de pointage manuel D-P04 reste possible après un rejet facial, même pendant le blocage ; elle compte dans l’alerte RH > 3 / mois. (4) Collaborateur `REFUSE` / `REVOQUE` ou appareil sans caméra frontale compatible → pointage **QR + GPS sans visage**, statut `VALIDE` avec l’indicateur `verification_faciale` = `NON_CONSENTIE` / `NON_DISPONIBLE`, marqué « sans vérification faciale » et visible par le RH. |

**Précisions du 30/10/2026 (relecture testeur SCRUM-43 à 47, réponses Khaled) — Cible** :

| Réf. | Précision |
|---|---|
| **D-P06.a** (date de mise en service) | Dès le passage à **ACTIVE** : écran de consentement et enrôlement possibles (**pré-enrôlement**) ; le contrôle facial au pointage n’est **exigé qu’à partir de la date de mise en service**. |
| **D-P06.b** (INACTIVE) | INACTIVE : ni écran, ni enrôlement, ni contrôle ; statuts, traces et vecteurs sur les appareils **conservés** ; au retour à ACTIVE, tout reprend en l’état. Le retrait du consentement reste possible quand INACTIVE. |
| **D-P06.c** (garde-fou C-L-07) | Pas de verrou technique lié au juriste (règle de procédure) ; le passage à ACTIVE exige **trois conditions** : une **version de texte de consentement publiée** (D-P07.h), une **date de mise en service** renseignée et la case **« cadre légal validé »** cochée par RH / ADMIN (tracée en audit). À défaut → 422. |
| **D-P06.d** (lecture) | Tout utilisateur `USER` (mobile) **lit** l’état du réglage : actif, contrôle exigé à date, version et texte du consentement. Il ne le modifie pas. Le **seuil n’est pas exposé** au mobile (décision serveur). |
| **D-P07.a** (REFUSE qui se ravise) | Depuis son profil (« Activer la vérification faciale »), **sans déblocage RH** (premier enrôlement, libre) → `ENROLE`. |
| **D-P07.b** (REVOQUE qui reconsent) | Demande depuis le profil → `A_REENROLER` (= demande en attente de déblocage RH) → déblocage RH → `NON_ENROLE` (= enrôlement autorisé) → consentement + enrôlement à la connexion suivante → `ENROLE`. Pas de 6ᵉ statut. |
| **D-P07.c** (passage `ENROLE` → `A_REENROLER`, révisé ADR M09 face) | **Plus de bascule automatique à la connexion.** Le passage résulte d’une **demande explicite du collaborateur** depuis le nouvel appareil ; l’appli la propose quand l’appareil ne correspond pas à l’appareil enrôlé ou que le gabarit local manque (réinstallation). Raison sécurité : un mot de passe volé ne doit pas suffire à faire basculer et bloquer la victime. **L’ancien appareil enrôlé reste accepté jusqu’au déblocage RH** ; le déblocage invalide l’ancien appareil (`A_REENROLER` → `NON_ENROLE` → enrôlement) et son vecteur est effacé à la synchronisation suivante. Sans demande, un pointage depuis un autre appareil reste `REJETE_VERIFICATION_FACIALE_ABSENTE` (D-P08.c). |
| **D-P07.h** (texte de consentement) | Le texte est **publié et versionné par RH / ADMIN sur la Plateforme RH** et **servi au mobile par le serveur** (il n’est plus embarqué dans l’appli). Une version publiée devient la version courante ; elle n’est jamais modifiée ni supprimée (preuve du texte accepté). Toute nouvelle version publiée impose le reconsentement (D-P07.f). |
| **D-P07.d** (réseau) | **Enrôlement** : le serveur fait foi ; `ENROLE` seulement après confirmation serveur ; sans réseau, vecteur en attente et renvoi ; réponse 409 / 403 → vecteur effacé. **Retrait** : appliqué **immédiatement** sur l’appareil (effacement), puis synchronisé ; le retrait en attente est envoyé avant toute autre requête, notamment avant un pointage. |
| **D-P07.e** (déblocage RH) | **Motif obligatoire** ; tracé (auteur, date, collaborateur, statut avant / après, motif), conservé **5 ans** (C-L-02), visible dans le détail du collaborateur de l’écran « Vérification faciale » (RH / ADMIN, DIRECTION en lecture). **Personne ne débloque son propre ré-enrôlement → 403** (esprit D-H03 / C-M01-06) ; un RH est débloqué par un autre RH ou un ADMIN (pas de dépendance à la hiérarchie : DRH01 sans supérieur est débloqué par un autre RH / ADMIN). |
| **D-P07.f** (nouvelle version du texte) | Une nouvelle version publiée impose un **reconsentement à la connexion suivante, sans ré-enrôlement** : accepter → reste `ENROLE` (nouvelle version tracée) ; refuser → `REVOQUE` (vecteur effacé). Un `REFUSE` ne voit pas d’écran. |
| **D-P07.g** (appareil incompatible) | L’incompatibilité (pas de caméra frontale, modèle non chargeable) est **constatée par l’appli** à l’enrôlement, pas déclarée par le collaborateur ; l’appareil est marqué incompatible côté serveur ; il **ne peut pas être enrôlé** ; le collaborateur reste `NON_ENROLE` et pointe en QR + GPS `NON_DISPONIBLE`. Un `ENROLE` ne devient jamais `NON_DISPONIBLE` sur son appareil enrôlé (caméra en panne → `REJETE_VERIFICATION_FACIALE_ABSENTE` puis D-P04). |
| **D-P08.a** (ordre des contrôles) | (1) blocage en cours → **409** avant tout ; (2) contrôles QR / GPS actuels (un rejet QR / GPS n’ouvre pas l’étape visage) ; (3) `REJETE_VERIFICATION_FACIALE_ABSENTE` puis `REJETE_VIVACITE` puis `REJETE_VISAGE_NON_RECONNU`. |
| **D-P08.b** (score) | Le seuil « **92 %** » est une **échelle produit** : score entier **0–100 calculé sur l’appareil** à partir de la comparaison faciale, **pas un pourcentage de ressemblance brut** ; la conversion et le seuil sont **à calibrer sur de vrais téléphones** et liés à la version du modèle facial. Accepté si **score ≥ seuil** (seuil entier 80–99). Score hors 0–100 ou résultat du vivant manquant → **400** (requête mal formée : aucun pointage rejeté enregistré, pas compté comme échec). Format technique : ADR. |
| **D-P08.c** (statut × appareil, réglage ACTIVE et date atteinte) | Contrôle appliqué à l’**ENTREE et à la SORTIE**. `ENROLE` sur appareil enrôlé → contrôle normal ; `ENROLE` sur autre appareil ou Flutter web → `REJETE_VERIFICATION_FACIALE_ABSENTE`. `REFUSE` / `REVOQUE` → `VALIDE` + `NON_CONSENTIE`. `NON_ENROLE` sur appareil marqué incompatible ou Flutter web → `VALIDE` + `NON_DISPONIBLE` ; `NON_ENROLE` sur appareil compatible sans décision → `REJETE_VERIFICATION_FACIALE_ABSENTE` (« Terminez votre enrôlement »). `A_REENROLER` depuis l’ancien appareil enrôlé → contrôle normal ; depuis un autre appareil → `REJETE_VERIFICATION_FACIALE_ABSENTE` puis D-P04. |
| **D-P09.a** (défis) | Les 2 défis sont **distincts** ; le chrono de 10 s démarre à l’affichage du premier défi et couvre les deux ; à l’enrôlement, les 3 prises suivent les défis et ne comptent pas dans les 10 s. |
| **D-P10.a** (compteur d’échecs) | Seuls `REJETE_VISAGE_NON_RECONNU` et `REJETE_VIVACITE` comptent ; rejets QR / GPS / ABSENTE et erreurs 400 sont **neutres** (ni comptés, ni remise à zéro). Compteur unique par collaborateur, **commun ENTREE / SORTIE**. Remise à zéro : pointage réussi, fin du blocage de 15 min, changement de jour calendaire (heure de Tunis). Tentative pendant le blocage → 409, aucun pointage créé, non comptée, trace technique conservée. |
| **D-P10.b** (destinataires) | Repli de l’alerte « 3 échecs » si aucun responsable D-H03 : destinataire spécial **`RH`** (tous les comptes RH), pas d’ADMIN. Le collaborateur n’est pas notifié en plus : la réponse 409 affiche le blocage et son heure de fin dans l’appli. |

Limite connue : le serveur fait confiance au score calculé par l’appareil (même nature que l’en-tête `X-Collaborateur-Id`) ; HMAC d’intégrité du payload de pointage = **Cible** (Could P10).

### 14.2 ter Horaires par site et heures supplémentaires — décisions client du 02/11/2026 (D-P11 à D-P16 — **Livré le 02/11/2026**, SCRUM-48 à SCRUM-51)

Besoin (client, 02/11/2026) : RH / ADMIN paramètrent par emplacement des horaires (ex. chantier 06:00–15:00) ; la pointeuse s’ouvre un peu avant et après (tolérance) ; au-delà, le RO demande à la RH des heures supplémentaires pour des collaborateurs nommés, qui ouvrent la pointeuse plus tôt / plus tard et sont comptées comme heures sup. **Pas de paie** : simple suivi exportable, sans majoration ni montant.

Décisions complémentaires du 02/11/2026 (2ᵉ tour, `docs/jira/decisions_M09_heures_sup.md`, SCRUM-48 à 51) : délai et expiration, jour fermé, appariement, vue du RO **tranchés par le client** ; les autres précisions marquées « choix par défaut » restent modifiables par le client. « RO » dans ce paragraphe = rôle `RO` **ou** `RESPONSABLE` (chef de département), périmètre toujours D-H03.

| ID | Décision |
|---|---|
| **D-P11** | **Horaire par site** : RH / ADMIN définissent pour chaque site un horaire **par jour de la semaine** (lundi → dimanche : heure de début, heure de fin, à la minute). Un jour sans horaire = **site fermé** ce jour-là. **Pas de jours fériés** dans cette version (un jour férié suit l’horaire de son jour de semaine). Deux **tolérances distinctes** par site : avant le début et après la fin, chacune de **0 à 90 min par pas de 15 min**, **60 min par défaut**. |
| **D-P11.a** (nuit) | Une fin **antérieure** au début signifie « le lendemain » (ex. 22:00–06:00) ; la journée de travail est rattachée à la **date du début**. Début = fin → 422. Les fenêtres (tolérances comprises) de deux jours consécutifs ne doivent pas se chevaucher → 422 `HORAIRES_CHEVAUCHANTS` ; deux fenêtres qui **se touchent exactement** sont acceptées : à l’instant commun, une ENTREE est rattachée à la journée **la plus tardive**, une SORTIE à la **plus ancienne** (choix par défaut). |
| **D-P11.b** (site sans horaire) | Un site sans aucun horaire garde le **comportement actuel** : pointage possible 24 h / 24, aucun contrôle d’heure, aucune heure sup comptée, aucune demande d’heures sup possible (422 `SITE_SANS_HORAIRE`). Déploiement site par site. |
| **D-P11.c** (modification) | Toute modification d’horaire ou de tolérance est tracée (auteur, date, avant / après, C-L-02) et s’applique aux pointages **postérieurs** à l’enregistrement ; les heures sup déjà comptées ne sont pas recalculées. Un **changement d’heures** sur un jour qui reste ouvert ne touche pas les demandes d’heures sup : la fenêtre élargie suit le nouvel horaire. |
| **D-P11.d** (jour devenu fermé — client) | Si un jour devient fermé (ou si le site n’a plus d’horaire), les demandes d’heures sup `EN_ATTENTE` ou `VALIDEE` portant sur ce jour sont **annulées automatiquement pour ce jour** ; s’il ne leur reste aucun jour, elles passent `ANNULEE`. Le demandeur est notifié, ainsi que les bénéficiaires si la demande était `VALIDEE`. |
| **D-P11.e** (lecture — choix par défaut) | L’horaire hebdomadaire complet est lisible par RH, ADMIN et DIRECTION ; collaborateur et RO ne lisent que la **fenêtre du jour du site scanné** (D-P16.c). |
| **D-P12** | **Fenêtre de pointage** d’un jour = [début − tolérance avant ; fin + tolérance après], élargie par les heures sup validées du collaborateur pour ce site et ce jour (D-P13.f). Elle s’applique à **ENTREE et SORTIE**, à l’heure **serveur** (Africa/Tunis), **bornes incluses**, comparaison **à la seconde** (choix par défaut). Pas de rattachement collaborateur → site : l’horaire du site s’applique à toute personne qui y pointe. |
| **D-P12.a** (rejet) | Pointage hors fenêtre → enregistré avec le statut **`REJETE_HORS_HORAIRE`** ; le message affiche la fenêtre du jour (ex. « Pointage ouvert de 05:00 à 16:00 ») ou « Site fermé aujourd’hui ». L’appli **ne propose pas** le bouton « pointage manuel » après ce rejet (choix par défaut) ; D-P12.c s’applique aux demandes manuelles issues des autres rejets. |
| **D-P12.b** (ordre des contrôles) | (1) blocage facial → 409 ; (2) QR ; (3) GPS (D-P01) ; (4) **horaire** ; (5) visage (D-P08). Un rejet horaire n’ouvre pas l’étape visage et est **neutre** pour le compteur D-P10.a. |
| **D-P12.c** (pointage manuel D-P04) | L’heure déclarée d’une demande de pointage manuel doit être dans la fenêtre du jour (élargie si heures sup validées), sinon 422 `HEURE_HORS_FENETRE` ; vérifié à la création et à la validation. Le valideur voit l’horaire du jour du site. |
| **D-P13** | **Demande d’heures sup** : le demandeur (identité lue dans le JWT) choisit **1 à 50 collaborateurs** (D-P13.g), **un site**, **une date ou une plage de dates continue de 31 jours maximum**, une ouverture **avant** et / ou **après** de **30 min à 4 h par pas de 30 min** de chaque côté (au moins un côté), et un **motif obligatoire**. Le « 2 h » cité par le client est un exemple, pas un minimum. Les jours de la plage où le site est fermé sont ignorés ; si tous le sont → 422 `AUCUN_JOUR_OUVERT`. Demande possible **jusqu’à l’ouverture de la fenêtre du premier jour ouvert de la plage** (instant précisé en D-P13.d) ; aucune demande après coup : 422 `PLAGE_DEJA_COMMENCEE`. |
| **D-P13.a** (demandeur) | Le demandeur doit être le **valideur D-H03 de chacun** des bénéficiaires (manager du nœud, ou premier ancêtre managé si le bénéficiaire est lui-même le manager) ; un seul hors périmètre → **403** pour toute la demande. On ne peut donc pas se désigner soi-même. Rôles admis comme demandeur : `RO`, `RESPONSABLE` (chef de département), et RH / ADMIN s’ils sont valideurs D-H03. |
| **D-P13.b** (validation) | Valideur = **RH ou ADMIN**, **jamais le demandeur ni un bénéficiaire** → 403 (esprit D-H03 / C-M01-06). Décision **globale** (tous les bénéficiaires ou aucun) ; refus avec **motif obligatoire**. Statuts : `EN_ATTENTE` → `VALIDEE` / `REFUSEE` / `ANNULEE` / `EXPIREE` ; décider une demande hors `EN_ATTENTE` → 409. |
| **D-P13.c** (création directe RH) | RH / ADMIN peuvent créer une demande **directement `VALIDEE`**, pour tout collaborateur sauf eux-mêmes (403), motif obligatoire, tracée (auteur, date, « créée validée »). |
| **D-P13.d** (délai et expiration — client) | Instant limite = **ouverture de la fenêtre de pointage du premier jour ouvert de la plage**, heures sup comprises : avec ouverture avant = début − ouverture avant − tolérance avant (06:00 − 2 h − 60 min = **03:00**) ; avec ouverture après seulement = début − tolérance avant (**05:00**). À partir de cet instant : création refusée (422 `PLAGE_DEJA_COMMENCEE`) et une demande encore `EN_ATTENTE` passe à **`EXPIREE`** ; le demandeur est notifié. Décider une demande dont la fenêtre a ouvert → passage en `EXPIREE` puis 409 `STATUT_INCOMPATIBLE` (choix par défaut). |
| **D-P13.e** (annulation) | Le demandeur annule sa demande `EN_ATTENTE` ; RH / ADMIN annulent une demande `VALIDEE` dont la plage **n’a pas commencé** (instant D-P13.d, sinon 409). La RH ne peut pas annuler une demande `EN_ATTENTE` (elle la refuse) → 409 `STATUT_INCOMPATIBLE` ; un RH / ADMIN bénéficiaire ne peut pas annuler une demande qui le concerne → 403 `AUTO_VALIDATION_INTERDITE` (choix par défaut). **Pas de modification** : annuler puis refaire. |
| **D-P13.g** (bénéficiaires — choix par défaut) | **1 à 50** bénéficiaires par demande ; liste dédoublonnée ; bénéficiaire inactif ou introuvable → 422 `COLLABORATEUR_INVALIDE`. |
| **D-P13.h** (jour voisin — choix par défaut) | Une demande dont la fenêtre élargie d’un jour chevaucherait la fenêtre du jour voisin → 422 `HEURES_SUP_CHEVAUCHENT_JOUR_VOISIN`. |
| **D-P13.f** (effet) | Une demande `VALIDEE` élargit, pour chaque bénéficiaire, ce site et chaque jour ouvert de la plage, la fenêtre D-P12 : plage validée avant = [début − ouverture avant ; début[, plage validée après = ]fin ; fin + ouverture après] ; la tolérance reste **en plus** autour : fenêtre = [début − ouverture avant − tolérance avant ; fin + ouverture après + tolérance après]. Pour un même collaborateur, un même site et une même date, une seule demande `EN_ATTENTE` ou `VALIDEE` → 409 `CHEVAUCHEMENT_HEURES_SUP`. |
| **D-P14** | **Heures sup comptées** = temps **réellement pointé** (paires ENTREE / SORTIE, statuts `VALIDE` ou `VALIDE_MANUEL`, D-P14.a) **à l’intérieur des plages validées** (D-P13.f). Le temps pointé dans la tolérance n’est **jamais** compté ; sans demande validée, rien n’est compté. Total **par collaborateur, par site et par jour**, **arrondi à 15 min vers le bas**. |
| **D-P14.a** (appariement — client) | Chaque ENTREE est appariée à la **SORTIE suivante** du même collaborateur, même site, même journée de travail ; les paires **s’additionnent** ; toute ENTREE ou SORTIE **orpheline est ignorée**. Le jour est marqué **« incomplet »** s’il reste un pointage orphelin **une fois la fenêtre du jour fermée** (avant : « en cours ») ; les **paires complètes d’un jour incomplet sont comptées**. |
| **D-P15** | **Notifications** (au compte, repli sur la fiche — SCRUM-27) : demande créée → destinataire spécial **`RH`** (comptes RH uniquement, pas ADMIN — sémantique existante de `svc-notification`) ; validée → demandeur **et** chaque bénéficiaire (date(s), site, fenêtre) ; **créée validée** par RH / ADMIN → **bénéficiaires seulement** (ni l’auteur, ni `RH`) ; refusée → demandeur (motif) ; annulée par RH / ADMIN ou automatiquement (D-P11.d) → demandeur, et bénéficiaires si elle était `VALIDEE` ; **annulée par le demandeur** (`EN_ATTENTE`) → **aucune** notification ; expirée → demandeur. Les bénéficiaires ne sont pas notifiés d’une demande `EN_ATTENTE`, refusée ou expirée. (Précisions création directe / annulation / `RH` : choix par défaut.) |
| **D-P16** | **Suivi des heures sup** sur la Plateforme RH, le mobile et l’écran de pointage (détail D-P16.a à D-P16.c) ; aucun calcul de paie. |
| **D-P16.a** (web) | Écran Plateforme RH « Heures supplémentaires » : demandes à valider, historique, heures comptées ; filtres période, site, collaborateur, direction ; **export CSV** (matricule, nom, site, date, horaire du jour, plage validée, ENTREE, SORTIE, heures sup comptées hh:mm, référence de la demande, pointage complet / incomplet). RH / ADMIN ; DIRECTION en lecture. |
| **D-P16.b** (mobile — client pour la vue RO) | Le collaborateur voit ses heures sup validées à venir et ses heures comptées (les siennes seulement). Le RO (ou chef de département) crée, suit et annule ses demandes et voit les **heures comptées des bénéficiaires de ses propres demandes, et seulement celles-là** (autre collaborateur → 403). |
| **D-P16.c** (écran de pointage) | L’écran de pointage affiche, pour le site du QR scanné, la fenêtre du jour (pas l’horaire hebdomadaire, D-P11.e) : horaire du jour, la fenêtre ouverte et les heures sup validées du jour ; même information dans le message de rejet D-P12.a. |

### 14.2 quater Temps de travail par collaborateur — besoin client du 05/11/2026 (D-P17 — **Livré le 06/11/2026**)

Besoin (client, 05/11/2026) : « dans la rubrique pointage, je veux voir les heures de pointage entrée / sortie pour chaque collaborateur et ses heures de travail ». Simple suivi en lecture, **aucun calcul de paie ni d’absence**. Toutes les précisions ci-dessous sont des **choix par défaut** (fiche `docs/jira/fiche_M09_temps_travail.md`), modifiables par le client ; elles réutilisent l’appariement D-P14.a déjà tranché par le client.

| ID | Décision |
|---|---|
| **D-P17** | **Vue « Temps de travail »** : nouvel onglet de la page « Sites de pointage » de la Plateforme RH, à côté de « Pointages » (liste brute, inchangée). **Une ligne par collaborateur × journée de travail × site** ; un collaborateur qui a pointé sur deux sites le même jour a deux lignes. Lecture seule. Calcul **à la volée** à partir des pointages : rien n’est stocké, aucun pointage n’est modifié ; un pointage manuel validé après coup apparaît à la consultation suivante. |
| **D-P17.a** (pointages retenus) | Seuls les statuts `VALIDE` et `VALIDE_MANUEL` sont retenus (comme D-P14). Tous les `REJETE_*` sont exclus, ainsi que les demandes de pointage manuel en attente ou refusées. Un pointage `VALIDE_MANUEL` est marqué « manuel » à l’affichage et dans l’export. Un même collaborateur forme une seule ligne quel que soit l’identifiant porté par ses pointages (fiche ou compte). |
| **D-P17.b** (journée de travail) | Site doté d’un horaire : journée **enregistrée sur le pointage** (D-P11.a : poste de nuit rattaché à la date du début). Site sans horaire (D-P11.b), ou pointage sans journée enregistrée (antérieur à l’horaire du site) : **date calendaire Africa/Tunis de l’ENTREE** ; une SORTIE après minuit est rattachée à la journée de l’ENTREE ouverte qui la précède si elle survient **au plus 16 h** après cette ENTREE, sinon elle est rattachée à sa propre date (et sera orpheline). |
| **D-P17.c** (appariement) | **Identique à D-P14.a** : pointages triés par heure serveur ; chaque ENTREE est appariée à la SORTIE suivante du même collaborateur, même site, même journée ; une nouvelle ENTREE rend la précédente orpheline (ENTREE, ENTREE, SORTIE : la deuxième ENTREE forme la paire) ; une SORTIE sans ENTREE est orpheline. Une ENTREE sur le site A et une SORTIE sur le site B donnent deux orphelins. |
| **D-P17.d** (calcul) | Durée d’une paire = SORTIE − ENTREE, à la seconde. **Total travaillé du jour** = somme des paires, **tronqué à la minute** (pas d’arrondi au quart d’heure, contrairement à D-P14). Le temps entre une SORTIE et l’ENTREE suivante (**pause**) n’est pas compté. Les orphelins ne sont pas comptés. Le total est le temps **réellement pointé** : il n’est pas borné par l’horaire du site et inclut le temps passé dans la tolérance et dans les heures sup. Jour sans paire complète : total `00:00`. |
| **D-P17.e** (état du jour) | **Complet** : aucun orphelin. **En cours** : un orphelin et la fenêtre du jour pas encore fermée (site avec horaire : fin + tolérance après + ouverture après des heures sup validées du collaborateur, comme D-P14.a ; site sans horaire : ENTREE ouverte depuis moins de 16 h). **Incomplet** : un orphelin une fois la fenêtre fermée. Les paires complètes d’un jour incomplet ou en cours sont comptées. |
| **D-P17.f** (affichage) | Colonnes : matricule, nom, unité d’affectation, site, date, **paires** (« 08:02 → 12:01 · 13:00 → 17:05 » ; orphelin affiché « 08:02 → — » ou « — → 17:05 », distingué et non compté ; « manuel » sur un pointage `VALIDE_MANUEL`), première entrée, dernière sortie, total `hh:mm`, état. Heures en Africa/Tunis, à la minute ; une SORTIE du lendemain est suffixée « (J+1) ». Jours sans aucun pointage retenu : **aucune ligne** (pas de calcul d’absence). Collaborateur inactif : ses lignes restent visibles (historique). |
| **D-P17.g** (filtres et période) | Filtres : période (du / au, **7 derniers jours, aujourd’hui compris, par défaut**), collaborateur, site, **unité** (direction, département ou service, sous-unités comprises, selon l’affectation **actuelle** du collaborateur), état. Période de **31 jours au plus** → sinon 400 `PERIODE_TROP_LONGUE` ; fin avant début → 400 `PERIODE_INVALIDE` ; identifiant de filtre mal formé → 400 ; identifiant inconnu → liste vide. Le filtre s’applique à la **journée de travail** (D-P17.b). |
| **D-P17.h** (totaux) | Calculés sur **tout le résultat filtré** (pas seulement la page affichée) : total travaillé `hh:mm` (peut dépasser 24 h, ex. `152:30`), nombre de journées, nombre de journées incomplètes et en cours ; **synthèse par collaborateur** (matricule, nom, journées, total `hh:mm`, journées incomplètes). |
| **D-P17.i** (export CSV) | Mêmes filtres, même plafond de 31 jours (400 au-delà). Une ligne du CSV par ligne de la vue : matricule, nom, direction, département, service, site, date, paires (texte, ex. `08:02-12:01 | 13:00-17:05`), nombre de paires, première entrée, dernière sortie, total `hh:mm`, total en minutes, état, présence d’un pointage manuel (oui / non). Même format de fichier que l’export D-P16.a (séparateur, encodage). |
| **D-P17.j** (heures sup) | **Pas de colonne heures sup** dans cette vue (le plus simple) : le suivi des heures sup reste l’écran D-P16.a. Le total D-P17.d inclut le temps pointé en heures sup ; les deux écrans ne se recalculent pas l’un l’autre. |
| **D-P17.k** (droits) | RH et ADMIN : lecture et export. DIRECTION : lecture et export, aucune action. `COLLABORATEUR`, `RO`, `RESPONSABLE` : **403** sur l’API (l’écran n’est pas accessible hors Plateforme RH). Vue mobile (le collaborateur voit son temps ; le RO celui de son périmètre D-H03) : **Cible, lot ultérieur** — précisée par D-N02 (lot 2 UAT, 06/11/2026). |

### 14.2 quinquies Précisions d’affichage après la recette UAT du 06/11/2026 (D-P18 — choix par défaut, à confirmer client)

Aucune règle de calcul D-P11 à D-P17 ne change ; seules la présentation et la lisibilité sont précisées.

| ID | Décision |
|---|---|
| **D-P18.a** (site sans horaire, SIT-4) | Un site **sans aucun horaire** (D-P11.b) affiche sa grille hebdomadaire « Non défini » sur les 7 jours, avec le message « Aucun horaire : le pointage est possible à toute heure ». « Site fermé » n’est affiché que pour un jour sans horaire **d’un site qui a au moins un jour paramétré**. |
| **D-P18.b** (séquences, PTG-4) | L’onglet « Pointages » signale, sur les pointages retenus (`VALIDE`, `VALIDE_MANUEL`), ceux qui sont **orphelins** au sens de D-P17.c : pastille « Entrée sans sortie » ou « Sortie sans entrée » (même calcul que le Temps de travail, pas de second algorithme). Une ENTREE devenue orpheline parce qu’elle est en cours (D-P17.e) est marquée « En cours », pas en anomalie. Aucune notification, aucun blocage au moment du pointage (refuser une 2ᵉ ENTREE reste hors périmètre). |
| **D-P18.c** (même minute, TPS-2) | Quand deux pointages d’un même collaborateur tombent dans la même minute, les heures sont affichées à la **seconde** (hh:mm:ss) dans les paires, la liste et l’export, pour rendre l’ordre lisible. Le tri reste l’heure serveur à la seconde (D-P17.c). |
| **D-P18.d** (état « En cours », TPS-2) | La règle D-P17.e est maintenue (site sans horaire : « En cours » tant que l’ENTREE ouverte a moins de 16 h ; ensuite « Incomplet »). L’état « En cours » affiche l’instant où il basculera (« En cours jusqu’au jj/mm hh:mm »). Une journée dont cet instant est passé ne doit **jamais** être « En cours » : c’est le critère de recette (le constat TPS-2 du 06/11 n’est une anomalie que s’il a été fait après 11:13, ENTREE à 19:13 le 05/11). |
| **D-P18.e** (durées courtes, TPS-1) | La troncature à la minute de D-P17.d est maintenue ; les totaux à 00:00 du kit de démo viennent de pointages de quelques secondes. La démonstration se fait avec des pointages de plusieurs heures (fiche lot 0, données). |

### 14.2 sexies Retards (D-P19 — recette UAT du 06/11/2026, lot 2, fiche `docs/jira/fiche_lot2_uat.md`, **Cible**, choix par défaut à confirmer client)

Le client demande de voir les « retards » d’un collaborateur ; aucune règle n’existait. Choix par défaut, le plus simple, sur la base de D-P11 et D-P17 :

| ID | Décision |
|---|---|
| **D-P19.a** | Retard calculé seulement pour une journée de travail (D-P17.b) sur un site **doté d’un horaire ce jour-là** ; site sans horaire ou jour fermé : pas de retard (« — »). |
| **D-P19.b** | Heure de référence = **début de l’horaire du jour** du site (ni la tolérance, ni l’ouverture des heures sup), selon l’horaire **en vigueur à la date** (historique D-P11.c). |
| **D-P19.c** | Retard = première ENTREE retenue (`VALIDE` ou `VALIDE_MANUEL`, heure déclarée pour un manuel) de la journée sur ce site − (début + délai de grâce), s’il est positif ; à la seconde puis tronqué à la minute ; 0 minute n’est pas un retard. Calcul à la volée, rien n’est stocké. |
| **D-P19.d** | Délai de grâce : **0 min** par défaut ; réglable de 0 à 60 min dans les Paramètres (D-R06). |
| **D-P19.e** | Première pointage du jour = SORTIE, ou aucune ENTREE : pas de retard calculable (« — »). Jour sans pointage : **aucune absence calculée** (D-P17.f). |
| **D-P19.f** | Information seulement : **aucune notification, aucune sanction ni retenue**, aucune donnée de paie. |
| **D-P19.g** | Affichage : colonne « Retard » de la vue et de l’export Temps de travail ; synthèse (nombre de retards, cumul) dans la fiche collaborateur web, la fiche site, « Mes pointages » et la fiche d’équipe mobile (D-N02). Droits : D-P17.k pour le web, D-N02 pour le mobile. |

### 14.2 septies Alerte d’échecs de pointage répétés (D-P20 — demande de l’utilisateur du 09/11/2026, **Cible**, choix par défaut validés par l’utilisateur)

Constat du 09/11/2026 sur le kit : 7 pointages refusés de suite (hors zone, précision, faux GPS) n’alertent personne. Le refus lui-même reste conforme (D-P01) : le pointage refusé est **conservé avec son statut `REJETE_*` et son motif** (preuve en cas de contestation, base du pointage manuel D-P04, base du comptage ci-dessous) et n’entre dans aucun calcul (temps de travail, retards, heures sup ne retiennent que `VALIDE` et `VALIDE_MANUEL`).

| ID | Décision |
|---|---|
| **D-P20.a** | Échecs comptés : `REJETE_HORS_ZONE`, `REJETE_PRECISION_GPS`, `REJETE_POSITION_SIMULEE`. Non comptés : hors horaire (D-P12), QR invalide / expiré / révoqué, site inactif, emplacement absent, échecs faciaux (alerte propre D-P10). |
| **D-P20.b** | Fenêtre : **journée calendaire** (Africa/Tunis), par collaborateur, tous sites confondus. Un rejeu idempotent (même clé) ne compte pas deux fois. |
| **D-P20.c** | Seuil : **5** échecs comptés dans la journée (propriété, réglable au lot 3 dans les Paramètres, D-R06). |
| **D-P20.d** | À l’atteinte du seuil : **une seule alerte par collaborateur et par journée** (les échecs suivants du même jour n’alertent plus). |
| **D-P20.e** | Destinataires : le **responsable D-H03** du collaborateur (son compte, repli sur la fiche) **et toutes les RH** (destinataire `RH`). Sans responsable : RH seulement. Jamais ADMIN ni DIRECTION en tant que tels. |
| **D-P20.f** | Contenu : titre « Pointages refusés à répétition — Prénom Nom » ; texte : nombre d’échecs du jour, dernier motif en clair (ex. « hors zone, 79,9 m pour une zone de 50 m »), site, heure. La notification ouvre la fiche du collaborateur (`objet_type` = `COLLABORATEUR`, `objet_id` = fiche) : modale collaborateur sur le web, fiche d’équipe sur mobile pour le responsable. |
| **D-P20.g** | Information seulement : **aucun blocage du pointage**, aucune sanction ; le pointage manuel reste possible. Envoyée après l’enregistrement du refus (après commit) ; une panne de Kafka ou du référentiel n’empêche ni le refus ni la réponse au collaborateur. |

### 14.2 octies Sécurisation du pointage manuel D-P04 (D-P21 à D-P26 — demande de l’utilisateur du 10/11/2026, **Cible**, choix par défaut « le plus sûr » validés sur le principe par l’utilisateur, valeurs à confirmer client)

Besoin (Khaled, 10/11/2026) : « sécuriser le pointage au maximum », en combinant plafond de distance, alerte au valideur et incitation au mode écran. Faille constatée : un collaborateur chez lui à 08:00 scanne une photo du QR **papier** (statique 90 jours), il est refusé hors zone à 3 450 m, demande un pointage manuel ; le responsable valide à 10:00 en ne voyant qu’un motif texte, et le pointage compte à 08:00. Constats complémentaires dans le code du 10/11 : l’API de création accepte encore une `heure_declaree` et un `type` libres (jusqu’à 7 jours en arrière, dans la fenêtre du jour), et n’importe quel statut `REJETE_*` est rattrapable (QR invalide, faux GPS, hors horaire si l’heure est réécrite). D-P04 reste le principe ; D-P21 à D-P26 le restreignent. Rien ne modifie le contrôle du pointage lui-même (D-P01, D-P05, D-P08, D-P12).

| ID | Décision |
|---|---|
| **D-P21** (refus rattrapables) | Seuls ces refus ouvrent une demande de pointage manuel : `REJETE_HORS_ZONE` et `REJETE_PRECISION_GPS` (sous réserve de D-P22), `REJETE_VISAGE_NON_RECONNU`, `REJETE_VIVACITE`, `REJETE_VERIFICATION_FACIALE_ABSENTE` (D-P10.3 inchangé : la position a déjà été acceptée à ce stade). **Jamais rattrapables** → 422 `POINTAGE_NON_RATTRAPABLE` : `REJETE_POSITION_SIMULEE` (tentative de fraude), `REJETE_HORS_HORAIRE` (D-P12.a, désormais contrôlé à la création), `REJETE_QR_INVALIDE`, `REJETE_QR_EXPIRE`, `REJETE_QR_REVOQUE`, `REJETE_SITE_INACTIF`, `REJETE_EMPLACEMENT_ABSENT` (aucune preuve de présence ou site non exploitable : à corriger par la RH sur le site / le QR, pas par une demande). Message : « Ce refus ne peut pas faire l’objet d’un pointage manuel : <raison en clair>. » |
| **D-P21.b** (une demande par refus — 11/11) | **Une seule demande par pointage refusé, quelle que soit son issue** (`EN_ATTENTE`, `VALIDEE`, `REFUSEE`, `EXPIREE`) → 409 `DEMANDE_DEJA_FAITE` « Une demande de pointage manuel a déjà été faite pour ce refus (PM-AAAAMM-NNNN). ». Après un refus du valideur ou une expiration, le collaborateur doit pointer à nouveau. `DEMANDE_DEJA_EN_COURS` reste réservé au ré-enrôlement facial (D-P07) et n’est pas utilisé pour le pointage manuel. |
| **D-P21.c** (ordre des contrôles à la création — 11/11) | Le premier contrôle en échec donne la réponse : (1) 401 sans jeton ; (2) 403 `IDENTITE_INCOHERENTE` (en-tête ≠ JWT) ; (3) 400 corps invalide (champ obligatoire, justification 10–500) ; (4) 403 `HORS_PERIMETRE` « Ce pointage n’existe pas ou ne vous appartient pas. » pour un pointage **inconnu ou d’un autre collaborateur** (même réponse, pas d’énumération ; remplace 404 `POINTAGE_INTROUVABLE` sur cette route) ; (5) 400 `CHAMP_NON_MODIFIABLE` ; (6) 422 `POINTAGE_NON_REJETE` (pointage valide) ; (7) 409 `DEMANDE_DEJA_FAITE` ; (8) 422 `POINTAGE_NON_RATTRAPABLE` ; (9) 422 `POSITION_ABSENTE` ; (10) 422 `PRECISION_TROP_FAIBLE` ; (11) 422 `DISTANCE_TROP_GRANDE` (précision contrôlée avant la distance : une distance mesurée à ± 650 m ne prouve rien — arbitrage ADR du 11/11) ; (12) 422 `DELAI_DEMANDE_DEPASSE` ; (13) 422 `HEURE_HORS_FENETRE` (D-P12.c). `HEURE_FUTURE` et `HEURE_TROP_ANCIENNE` disparaissent (heure figée, D-P23). |
| **D-P21.d** (motifs en clair — 11/11) | Message des 422 = « Ce refus ne peut pas faire l’objet d’un pointage manuel : » + motif ; le même motif est servi dans `manuel_impossible_motif` (D-P22.a). Motifs : faux GPS « position simulée détectée » ; hors horaire « pointage hors de l’horaire du site » ; QR invalide « code QR non reconnu, pointez avec le code QR du site » ; QR expiré « code QR expiré, prévenez les RH » ; QR révoqué « code QR révoqué, prévenez les RH » ; site inactif « site inactif, prévenez les RH » ; emplacement absent « emplacement du site non défini, prévenez les RH » ; position absente « position GPS absente » ; distance « vous étiez à 3 450,0 m du site, 300 m au plus » ; précision « précision de votre position insuffisante (± 650,0 m, 300 m au plus) » ; délai « délai de demande dépassé (2 heures après le pointage refusé du 10/11 à 08:02) » ; déjà faite « une demande a déjà été faite pour ce refus (PM-AAAAMM-NNNN) ». Distances et précisions affichées au dixième de mètre (format français), comparées sur la valeur enregistrée. |
| **D-P21.a** (position absente) | Un refus rattrapable sans position exploitable (latitude, longitude ou précision absente) → 422 `POSITION_ABSENTE` « Position GPS absente : un pointage manuel n’est pas possible. Activez la localisation et pointez à nouveau sur le site. » Révise § 14.4 « GPS indisponible → pointage manuel » : sans position, pas de pointage manuel. S’applique **à tous les refus rattrapables, faciaux compris** (cas anormal, la position ayant été acceptée avant l’étape visage) (11/11). |
| **D-P22** (plafond de distance) | La tentative refusée doit avoir une **distance au site ≤ plafond** **et** une **précision GPS ≤ plafond**. Plafond **300 m** par défaut, **réglage société** de **100 à 1 000 m** (Paramètres D-R06 ; propriété en attendant le lot 3), identique pour tous les sites (plafond par site = Cible). Au-delà : **refus d’office à la création, 422** — `DISTANCE_TROP_GRANDE` « Vous étiez à 3 450 m du site : un pointage manuel n’est possible qu’à 300 m au plus. Rendez-vous sur le site et pointez à nouveau. » ou `PRECISION_TROP_FAIBLE` « La précision de votre position (± 650 m) est insuffisante pour un pointage manuel (300 m au plus). » Rien n’est créé ni envoyé au responsable ou aux RH (pas de circuit « RH seulement »). Le plafond en vigueur **à la création** s’applique ; un changement de réglage ne touche pas les demandes déjà créées. Les refus faciaux (D-P21) ne sont pas concernés (position déjà dans la zone). |
| **D-P22.b** (bornes et réglages — 11/11) | Comparaisons **incluses** côté collaborateur : distance = 300 m acceptée, précision = 300 m acceptée, demande à 2 h pile acceptée (à la seconde). Réglages D-P22, D-P23.a, D-P23.b au-dessus de leur borne haute (plafond > 1 000 m, délai de demande > 8 h, délai de décision > 72 h) : en propriété, **le service refuse de démarrer** avec un message nommant la propriété et la plage (jamais de valeur ramenée en silence) ; sous la borne basse (réglage plus strict, utile en recette, ex. expiration en 3 min), le service démarre avec un avertissement dans le journal (arbitrage ADR du 11/11) ; dans les Paramètres (lot 3), 400 `VALEUR_HORS_PLAGE`. |
| **D-P22.a** (bouton mobile) | Le serveur indique sur chaque pointage refusé renvoyé au mobile (réponse du pointage et « Mes pointages ») s’il est rattrapable (`manuel_possible`) et, sinon, la raison en clair (`manuel_impossible_motif`). L’appli n’affiche le bouton « Demander un pointage manuel » que si `manuel_possible` = vrai ; sinon elle affiche la raison. Le serveur reste seul juge (contrôle refait à la création). Calculés **à la lecture** (le délai s’écoule) dans l’ordre D-P21.c (étapes 6 à 13) ; pointage `VALIDE` ou `VALIDE_MANUEL` : les deux champs à `null` ; refus rattrapable : `true` et motif `null` (11/11). |
| **D-P23** (heure et type figés) | L’heure du pointage manuel est **toujours l’heure serveur de la tentative refusée** et son type celui de la tentative. Une requête qui envoie une `heure_declaree` ou un `type` différents → 400 `CHAMP_NON_MODIFIABLE` « L’heure et le type d’un pointage manuel sont ceux de la tentative refusée. » (identiques : acceptés et ignorés). D-P12.c (fenêtre du jour) reste vérifié à la création et à la validation. |
| **D-P23.a** (délai de demande) | La demande doit être créée **au plus 2 heures** après la tentative refusée (réglage société **15 min à 8 h**, D-R06), sinon 422 `DELAI_DEMANDE_DEPASSE` « La demande doit être faite dans les 2 heures qui suivent le pointage refusé (refus du 10/11 à 08:02). » Remplace `anciennete-max-jours` (7 jours). |
| **D-P23.b** (délai de décision) | Une demande `EN_ATTENTE` **expire 24 heures** après la tentative refusée (réglage société **4 à 72 h**, D-R06) → nouveau statut **`EXPIREE`**, sans pointage créé. Valider ou refuser une demande expirée (ou dont le délai est passé mais pas encore traitée par le planificateur) → passage en `EXPIREE` puis 409 `DEMANDE_EXPIREE` « Cette demande a expiré le 11/11 à 08:02 : elle ne peut plus être validée ni refusée. » Notification d’expiration au collaborateur (« Votre pointage manuel PM-… n’a pas été traité à temps et a expiré. Contactez votre responsable ou les RH. ») et au valideur attendu (ou `RH`). Les week-ends ne prolongent pas le délai (pas de calendrier ouvré). |
| **D-P23.c** (expiration, précisions — 11/11) | Échéance = heure de la tentative + délai, figée à la création ; la demande est expirée **à partir de l’échéance incluse** (24 h pile = expirée). Valider **ou refuser** après l’échéance → `EXPIREE` puis 409 `DEMANDE_EXPIREE` « Cette demande a expiré le 11/11 à 08:02 : elle ne peut plus être validée ni refusée. » Destinataires de l’expiration : le collaborateur et le **valideur figé à la création** (D-H03 au moment de la demande, comme pour la décision) ou `RH` si la validation revenait aux RH ; un changement de responsable pendant le délai ne réaffecte pas la demande (les RH peuvent toujours la décider). Notification au valideur : titre « Pointage manuel expiré — Prénom Nom (PM-AAAAMM-NNNN) », texte « La demande de pointage manuel PM-AAAAMM-NNNN de Prénom Nom (entrée du 10/11 à 08:02) a expiré le 11/11 à 08:02 sans décision. Aucun pointage n’a été enregistré. » ; au collaborateur : titre « Pointage manuel expiré — PM-AAAAMM-NNNN », texte de D-P23.b. Objet `POINTAGE_MANUEL`, événement `POINTAGE_MANUEL_EXPIRE`. Une demande expirée **ne compte pas** dans le compteur D-P04 (seules les `VALIDEE`). |
| **D-P24** (informations au valideur) | Liste et détail d’une demande, sur **mobile (« À valider », détail)** et **web (Pointages manuels, modale et page de détail)** : statut du refus en clair, **distance au site** et **rayon de la zone** (« 280 m du site, zone de 50 m »), **précision GPS** (« ± 35 m »), **mode QR du site** (Papier / Écran), heure de la tentative, **délai entre la tentative et la demande** (« demandée 1 h 40 après »), **échéance** (« expire le 11/11 à 08:02 »), **pointages manuels validés du mois** / seuil D-P04, **refus de pointage du jour** (compteur D-P20). **Aucune carte, aucune coordonnée** (latitude / longitude) n’est affichée, ni au valideur ni aux RH (minimisation, C-L-03) : elles restent en base pour la preuve en cas de contestation (C-L-01). |
| **D-P24.a** (signaux de vigilance) | Une demande porte un **signal de vigilance** pour chacun de ces cas, calculé à la création et figé : (1) distance > **2 × rayon** du site ; (2) précision GPS > rayon du site ; (3) site en mode **PAPIER** ; (4) manuels validés du mois ≥ seuil D-P04 ; (5) refus d’origine facial (`REJETE_VISAGE_NON_RECONNU`, `REJETE_VIVACITE`, `REJETE_VERIFICATION_FACIALE_ABSENTE`) ; (6) demande faite plus de **30 min** après la tentative. Affichage : pastille « Vigilance » dans les listes, bandeau listant les signaux en clair dans le détail (ex. « Position à 280 m du site (zone de 50 m) », « Site à QR papier : le code peut avoir été photographié »). Filtre « Avec signal de vigilance » dans la liste RH. |
| **D-P24.c** (calcul des signaux — 11/11) | Seuils **stricts** : distance = 2 × rayon, précision = rayon, délai = 30 min → pas de signal. Signaux (1) et (2) calculés pour **tout** refus qui a une position, faciaux compris. Signal (4) : demandes `VALIDEE` du collaborateur dont l’heure tombe dans le **mois civil Africa/Tunis** de la tentative, demande en cours exclue ; signal si ce nombre **≥ seuil** (valider celle-ci dépasserait le seuil, cohérent avec l’alerte RH D-P04 « > seuil » après validation). Le compteur affiché au valideur (D-P24) est la valeur courante. Données anciennes : site sans rayon → rayon par défaut de son type (20 m extérieur, 50 m intérieur ; 50 m sans type) ; site sans mode QR → traité comme **PAPIER** (mode historique unique avant D-P05). |
| **D-P24.d** (qui voit les signaux — 11/11) | Signaux, compteurs et délais ne sont servis qu’aux **décideurs et lecteurs** : valideur attendu, RH, ADMIN, DIRECTION (lecture). Le **demandeur ne les voit pas** (ni sur mobile ni dans l’API de ses demandes) : il voit son numéro, statut, heure, justification, échéance, décision et motif. Les messages 422 de la création, qui portent sa propre distance ou précision, restent affichés. |
| **D-P24.e** (délais affichés — 11/11) | Délai tentative → demande et tentative → décision en **minutes entières, tronquées**, enregistrés ; affichés « 40 min » sous 1 h, sinon « 1 h 40 » (ex. « 26 h 05 »). |
| **D-P24.b** (validation malgré un signal) | Valider une demande qui porte au moins un signal exige un **commentaire du valideur** (10 à 500 caractères) saisi dans la fenêtre de confirmation (D-L03, D-L01.d), qui rappelle les signaux ; sans commentaire → 400 `COMMENTAIRE_OBLIGATOIRE` « Un commentaire est obligatoire pour valider une demande signalée. » Sans signal, le commentaire est facultatif. Le refus garde son motif obligatoire (inchangé). Précisions (11/11) : s’applique à **tout décideur**, RH et ADMIN compris (y compris quand ils décident une demande adressée à un responsable). Longueur comptée en caractères **après suppression des espaces de début et de fin** ; espaces seuls = vide. Avec signal et vide → 400 `COMMENTAIRE_OBLIGATOIRE` ; non vide de 1 à 9 caractères (avec ou sans signal) → 400 `COMMENTAIRE_TROP_COURT` « Le commentaire doit faire au moins 10 caractères. » ; plus de 500 → 400 `COMMENTAIRE_TROP_LONG` « Le commentaire ne peut pas dépasser 500 caractères. » Un commentaire fourni sans signal est stocké (après suppression des espaces). |
| **D-P25** (mode ÉCRAN) | Pas d’interdiction ni de plafond différent pour les sites **PAPIER** (rien ne casse sans décision du client). Plateforme RH : sur la liste et la fiche d’un site PAPIER, bandeau d’information « QR papier : un code imprimé peut être photographié et scanné hors du site. Le mode Écran (code renouvelé toutes les 30 secondes) est recommandé. » (RH / ADMIN ; DIRECTION en lecture) ; la liste des sites affiche une colonne « Mode QR ». Le signal D-P24.a (3) informe le valideur. Interdire le pointage manuel sur les sites PAPIER = option client (§ 23). |
| **D-P26** (traçabilité) | La demande garde, figés à la création : distance, précision, rayon et mode QR du site, statut du refus, signaux de vigilance, plafond appliqué, échéance ; à la décision : décideur, date, commentaire ou motif, et le **délai tentative → décision**. Trace conservée **5 ans** (C-L-02), visible des RH / ADMIN / DIRECTION dans le détail. Une création refusée d’office (422 D-P21, D-P22, D-P23.a) **n’est pas notifiée** (réponse immédiate au collaborateur) et ne crée aucune demande ; elle est journalisée côté serveur (collaborateur, pointage refusé, code d’erreur). La tentative refusée elle-même reste conservée (D-P20). |
| **D-P26.a** (reprise à la mise en service) | Les demandes déjà `EN_ATTENTE` au déploiement gardent leur heure ; leur échéance D-P23.b est calculée **depuis la date de déploiement** (pas d’expiration rétroactive en masse) ; leurs signaux sont calculés depuis la tentative d’origine. Les plafonds D-P21 / D-P22 ne s’appliquent qu’aux demandes créées après le déploiement. Date de déploiement (11/11) = **premier démarrage du service** avec la règle : une reprise au démarrage pose, sur chaque demande `EN_ATTENTE` **sans échéance**, échéance = maintenant + délai de décision, et ses signaux ; idempotente (une demande qui a déjà une échéance n’est pas touchée). |

### 14.2 nonies Notifications dynamiques de pointage au responsable et suivi d’équipe mobile (D-P27 à D-P28 — besoin utilisateur du 24/11/2026, **Livré**)

Besoin (utilisateur, 24/11/2026) : disposer d’un workflow dynamique côté notifications permettant à la RH de créer un workflow de pointage, cocher ou décocher la notification au responsable (RO) pour un site, plusieurs sites ou toute la société, et offrir au responsable sur mobile la liste des pointages de son équipe filtrable par période et recherchable par nom (strictement limitée à son équipe).

| ID | Décision |
|---|---|
| **D-P27** (workflow dynamique `POINTAGE`) | Le type d’objet événementiel **`POINTAGE`** (« Pointage », service propriétaire `svc-presence`) est ajouté au catalogue du moteur de workflow (`svc-workflow`), sans étape de validation humaine obligatoire (`effets = []`, sans création d’instance : `POST /internal/workflow/v1/instances` sur `POINTAGE` → 422 `TYPE_OBJET_SANS_INSTANCE`). **Non-blocage absolu (dérogation à D-W03)** : le pointage collaborateur n’est jamais bloqué ni refusé par l’absence de modèle, le mode `HERITE` ou une indisponibilité de `svc-workflow` (`POINTAGE` est exclu de `types-ouverts`). Au démarrage, seule l’activation `POINTAGE = HERITE` est amorcée, sans modèle actif pré-créé, pour préserver la non-régression (O4) et permettre la création directe du premier modèle dans la Plateforme RH. |
| **D-P27.a** (paramétrage dynamique) | Dans la Plateforme RH (`/app/parametres/workflows`), un modèle `POINTAGE` porte un bloc `notifications_dynamiques` versionné (D-W02 / D-W04, journal 5 ans C-L-02, RH/ADMIN en écriture, DIRECTION en lecture seule) : **`notifier_ro`** (booléen, **décoché `false` par défaut** à la création pour prévenir la fatigue de notification), **`portee_sites`** (`TOUTE_LA_SOCIETE` ou `SITES_SELECTIONNES`), **`site_ids`** (sites actifs de `svc-presence`, obligatoire ≥ 1 site si `notifier_ro = true` et `SITES_SELECTIONNES`, sinon erreur bloquante `SITES_REQUIS`), **`types_pointage`** (`ENTREE` / `SORTIE`, les deux cochés par défaut, non vide si `notifier_ro = true` sinon `TYPES_POINTAGE_REQUIS`), **`canal`** (`WEBSOCKET` par défaut ou `BOTH`). Publier une version avec `notifier_ro = false` est autorisé (désactivation propre et tracée). Prise d’effet immédiate après publication, activation/désactivation du modèle ou bascule `HERITE` ↔ `MOTEUR`. |
| **D-P27.b** (déclenchement et résilience) | Une notification est envoyée au responsable **si et seulement si** : le pointage est accepté **`VALIDE`** (QR papier/GPS ou borne écran ; jamais sur `REJETE_*`, jamais sur `VALIDE_MANUEL` ni sur rejeu idempotent), `POINTAGE` est en mode `MOTEUR`, un modèle actif publié a `notifier_ro = true`, le site et le type de pointage sont couverts par la règle, et le collaborateur a un responsable D-H03 actif **distinct de lui-même** (anti-auto-notification). L’évaluation et l’envoi s’exécutent **strictement après commit** de la transaction de pointage, de façon asynchrone et résiliente (une panne de `svc-workflow`, du référentiel ou de Kafka est journalisée sans jamais ralentir ni faire échouer le pointage). |
| **D-P27.c** (destinataire, contenu et navigation) | Adressée uniquement au **compte utilisateur du responsable D-H03** (repli fiche SCRUM-27 ; jamais aux autres RO ni aux RH). Identifiant `notification_id` déterministe dérivé du pointage, du destinataire et de l’événement **`POINTAGE_EQUIPE_EFFECTUE`**. Texte français sans code technique (D-L01), heure `Africa/Tunis` : sujet « Pointage — Prénom Nom », contenu « Prénom Nom a pointé son entrée / sa sortie à HH:mm sur le site « Libellé ». » ; `objet_type = COLLABORATEUR`, `objet_id =` fiche du collaborateur, `objet_numero =` matricule. Dans RH Connect, le tap sur la notification ouvre directement **`/equipe/pointages`** (repli rétro-compatible `/equipe/:id` via `COLLABORATEUR`). |
| **D-P28** (liste mobile des pointages d’équipe) | Complète D-N02 : l’endpoint `GET /api/rh/v1/mobile/presence/equipe/pointages` et l’écran mobile **« Pointages de l’équipe »** (`/equipe/pointages`, accessible depuis « Mon équipe » et les notifications D-P27.c) affichent les pointages (acceptés, manuels et refusés avec motif en clair, tri antéchronologique) des seuls collaborateurs actifs dont l’appelant est le **valideur D-H03**. Le périmètre est résolu côté serveur depuis le **JWT** à chaque appel (sans cache ; `X-Collaborateur-Id` incohérent → 403 `IDENTITE_INCOHERENTE` ; référentiel injoignable → 503 `REFERENTIEL_INDISPONIBLE`), en agrégeant les deux identifiants possibles (fiche et compte) des membres en base `presence_pointage`. |
| **D-P28.a** (filtres, recherche et anti-IDOR) | Filtre de **période** `du` / `au` (Africa/Tunis, **7 derniers jours inclus par défaut**, 31 jours au plus : `du > au` → 400 `PERIODE_INVALIDE`, > 31 j → 400 `PERIODE_TROP_LONGUE` ; raccourcis mobile Aujourd’hui, 7 jours, Ce mois, Personnalisée). **Recherche texte** `q` (≤ 100 car., sinon 400 `RECHERCHE_TROP_LONGUE`, insensible à la casse et aux accents sur nom, prénom et matricule) appliquée **uniquement dans l’équipe D-H03** : rechercher un collaborateur hors équipe renvoie une **liste vide (200)** sans aucune fuite. Cibler explicitement `collaborateur_id` hors périmètre (y compris inconnu, sans énumération) → **403 `HORS_PERIMETRE`**. Un appelant sans équipe reçoit une liste vide (200) et `403 HORS_PERIMETRE` sur tout `collaborateur_id`. Un clic sur un pointage ouvre la fiche d’équipe (`/equipe/:id`). |

### 14.2 decies Régimes de travail hebdomadaires, calcul hebdomadaire des heures supplémentaires et portail Web RO (D-P29 à D-P33 — validés le 08/12/2026)

Besoin client (08/12/2026, spec `docs/specs/SPEC-regimes-hebdo-portail-ro.md`) : rendre le régime de travail hebdomadaire entièrement paramétrable (40 h, 48 h, 50 h, 55 h, 60 h, forfait 26 jours cadres, etc.), calculer les heures supplémentaires au niveau de la semaine par rapport au régime en vigueur (une absence injustifiée compensant les dépassements journaliers de la même semaine), historiser les changements dynamiques de régime par collaborateur (par le RO sur son équipe ou la RH sur tous), et ouvrir un espace Web dédié aux responsables d'équipe dans la Plateforme RH (temps de travail, gestion des régimes et export Excel de leur équipe uniquement).

| ID | Décision |
|---|---|
| **D-P29** (catalogue paramétrable des régimes) | Les régimes de travail sont paramétrés par `RH` / `ADMIN` (`DIRECTION` lecture seule ; `RO` lecture des actifs pour sélection) dans `svc-presence` : mode **`HEBDOMADAIRE`** (`heures_hebdomadaires` 1–84 h, jours ouvrés, `heures_jour_reference`, `plafond_mensuel_heures`, `seuil_jour_travaille_heures` défaut `> 6 h`, `genere_heures_sup`) ou **`FORFAIT_JOURS`** (`forfait_jours_mensuel` 1–31 ex. 26 j cadres = 208 h, `genere_heures_sup = false`). Exactement un régime actif est marqué par défaut (amorçage : `REGIME_48H` par défaut + `REGIME_40H`, `REGIME_50H`, `REGIME_55H`, `REGIME_60H`, `CADRE_26J`). Suppression refusée si référencé ou par défaut (`409`) ; archivage préservant l'historique ; audit 5 ans (C-L-02). |
| **D-P30** (affectation datée historisée) | Chaque collaborateur possède un historique d'affectations `[date_debut, date_fin]` sans chevauchement (repli automatique sur le régime par défaut si aucune ligne ne couvre la date `d`). Changement permanent (`date_fin = null`) : clôture automatique de la précédente à `date_debut - 1`. Changement temporaire (`date_fin != null`, `retour_regime_precedent = true`) : découpage transactionnel en 3 tranches contiguës. Modifiable par `RH` / `ADMIN` sur tous et toutes dates ; par `RO` / `RESPONSABLE` sur leur périmètre D-H03 uniquement (`403 HORS_PERIMETRE` sinon) et à compter du début du cycle mensuel en cours (`date_debut >= 27/M-1`, sinon `422 DATE_HORS_CYCLE_RO`). |
| **D-P31** (calcul hebdomadaire des HS et prorata) | Le cycle mensuel `[27/M-1 .. 26/M]` est découpé en semaines civiles Lundi→Dimanche. Pour chaque semaine (y compris semaines partielles aux bornes 27/26 ou changement de régime en milieu de semaine), le plafond est la somme proratisée par jour ouvré : $\sum R(d).\text{heures\_hebdo} / \|R(d).\text{jours\_ouvres}\|$. En mode `HEBDOMADAIRE` : `HN = min(H_semaine, plafond)` et `HS 175% = max(0, H_semaine - plafond)` ; si `HN_cycle > plafond_mensuel`, l'excédent constitue les **Heures 100 %**. Les demandes préalables `D-P13` restent découplées (élargissement fenêtre de pointage sur site), tandis que Temps de travail et Export Excel calculent les HS directement sur les pointages validés vs le régime. |
| **D-P32** (congés `C`, jours fériés `JF`, absences `A` et cadres 26 j) | Sur un jour ouvré du régime sans pointage : un **congé approuvé (`C`)** ou un **jour férié (`JF`)** crédite `heures_jour_reference` en heures normales (jamais d'HS générées par des congés seuls) ; seule l'**absence non justifiée (`A`)** vaut `0 h` et compense les dépassements journaliers de la même semaine. Pour **`FORFAIT_JOURS`** (ex. Cadres 26 j = 208 h) : toujours **0 h sup** (`HS 175% = 0`) et 0 h 100 % ; le forfait `forfait_jours_mensuel × heures_jour_reference` est minoré uniquement des absences non justifiées `A` (`× heures_jour_reference`). `JOUR TRAVAILLE` compte les jours strictement `> seuil_jour_travaille_heures` (6 h par défaut). L'export Excel génère dynamiquement toutes les colonnes de `27/M-1` à `26/M` (y compris le 31) avec les vraies formules Excel évaluées. |
| **D-P33** (Portail Web Espace Responsable d'équipe) | Les comptes **`RO`** et **`RESPONSABLE`** sans rôle back-office peuvent se connecter à `rh-admin-web` sur un **Espace Responsable d'équipe** strictement cantonné à leur périmètre D-H03 : 2 entrées de menu uniquement (**Temps de travail & Export** `/app/equipe/temps-travail` et **Régimes de mon équipe** `/app/equipe/regimes`). Tout accès aux écrans RH/Admin est bloqué côté front (`RequireBackofficeAccess`) et côté API (`403`). Les endpoints `/api/rh/v1/presence/equipe/**` résolvent toujours le périmètre depuis le JWT serveur et renvoient `403 HORS_PERIMETRE` pour tout collaborateur hors équipe (y compris dans l'export Excel multi-collaborateurs). |
| **D-P34** (extension complète du Portail Web RO — validé le 09/12/2026) | L'**Espace Responsable d'équipe** dans `rh-admin-web` (rôles `RO` / `RESPONSABLE` sans rôle back-office) est étendu en **lecture et actions** sur le périmètre D-H03 uniquement : (1) **Mon équipe** (`/app/equipe`) et **Fiche collaborateur équipe** 4 onglets (`/app/equipe/:id` : *Informations & Régime*, *Pointages & Temps*, *Demandes M01*, *Évaluations* — sans plaintes, sans alertes d'écart RH, sans solde de congés global ni champs personnalisés) ; (2) **Pointages de l'équipe** (`/app/equipe/pointages`, validés + refusés + demandes de pointage manuel à traiter + demandes d'heures sup RO) ; (3) **Demandes & À valider** (`/app/equipe/demandes`, `/app/taches`, `/app/workflows/delegations` : demandes M01 héritées, pointages manuels hérités, tâches moteur `svc-workflow` et délégations) ; (4) **Évaluations de l'équipe** (`/app/equipe/evaluations` et `/app/equipe/evaluations/:id` : suivi, notation générale/technique et validation finale manager). |
| **D-P35** (complément M01 équipe dans `svc-referentiel-rh` — validé le 09/12/2026) | `svc-referentiel-rh` expose `GET /api/rh/v1/demandes-administratives/equipe` (`@PreAuthorize("hasRole('USER')")`, filtrable par `collaborateurId`, `statut`, `typeDemande`, `du`, `au`, `page`, `size`) retournant les demandes M01 dont l'appelant (résolu depuis le JWT) est le valideur D-H03 attendu ou a déjà pris une décision (`VALIDATION_RO` / `REFUS_RO`) sur le membre de son équipe (`403 HORS_PERIMETRE` si `collaborateurId` hors équipe). De même, `GET /demandes-administratives/{id}`, `/{id}/suivi` et `/{id}/historique` autorisent désormais le valideur D-H03 concerné (y compris sur les demandes en mode `MOTEUR` où `valideurAttendu` peut être null), tout en maintenant `403` pour tout autre tiers. |
| **D-P36** (mois civil `1er → dernier jour` et prorata des semaines partielles — validé le 09/12/2026) | La fenêtre mensuelle de pointage et d'export Excel est désormais le **mois civil complet** du **1er au dernier jour du mois** (`ym.atDay(1)` → `ym.atEndOfMonth()`, remplaçant l'ancien cycle `27/M-1 → 26/M` dans `CalculHebdoRegimeService.estCycleMensuelComplet`, `TempsTravailExcelService` et `ChampMois.cycleMensuelDepuisMois`). Les colonnes Excel affichent exactement les jours réels du mois (`1..28/29/30/31` sans colonnes de remplissage `27..30`). Pour les semaines partielles aux bornes du mois (ex. si le 1er tombe un mardi pour un régime 5 jours LUN–VEN, seuls mardi à vendredi = 4 jours ouvrés comptent pour un plafond de `4 × heures_hebdo / 5`, et de même en fin de mois), le plafond hebdomadaire reste proratisé au nombre réel de jours ouvrés du régime compris dans le mois. |
| **D-P37** (contrôle strict du périmètre GPS, 2 niveaux hors zone, alerte RO « trop loin » et activation localisation mobile — validé le 15/12/2026) | Le rayon de géofence d'un site est configurable de **5 m à 100 m** (ex. 5 m ou 30 m ; `min-radius-metres=5` backend + `RAYON_MIN=5` web). Le pointage reste strictement bloqué hors périmètre ou en cas de GPS invalide / imprécis / simulé, avec calcul Haversine de la distance et **deux niveaux de refus `REJETE_HORS_ZONE`** : (1) **hors périmètre proche** (`rayon < distance ≤ max(rayon, seuilTropLoin)`, défaut `seuilTropLoin = 50 m`, ex. 10 m pour un rayon de 5 m) : refus avec la distance mesurée et consigne explicite de se rapprocher du point de pointage, sans alerte RO immédiate ; (2) **trop loin** (`distance > max(rayon, seuilTropLoin)`, ex. > 50 m ou plusieurs km, formaté en `m` sous 1 km et `km` au-delà) : refus « Vous êtes trop loin du point de pointage (…) » **et alerte immédiate au RO** (valideur D-H03 résolu depuis le JWT, repli RH si absent ou auto-notification, sans coordonnées GPS dans le corps, cooldown anti-spam de 15 min par collaborateur/site, évènement `POINTAGE_TROP_LOIN`, en complément de D-P20). Côté mobile **RH Connect**, l'écran Pointage vérifie l'état du service de localisation (GPS) à l'ouverture, au retour en premier plan (`resumed`), avant le scan QR et avant l'envoi : s'il est désactivé, un bandeau et un dialogue proposent le bouton **« Ouvrir la localisation »** ouvrant directement les réglages système (`ACTION_LOCATION_SOURCE_SETTINGS` Android, réglages app iOS). |
| **D-P38** (pointage QR hybride Intérieur + Extérieur — validé le 17/12/2026, fiabilisation GPS mobile le 24/12/2026) | Pour fonctionner aussi bien en **intérieur** qu'en **extérieur** sans sacrifier l'anti-fraude (`position_simulee` toujours refusée, géofence serveur inchangée) : (1) **Mobile Android** (`MainActivity.kt`) utilise `FusedLocationProviderClient` (Google Play Services, `PRIORITY_HIGH_ACCURACY`, repli automatique `LocationManager` FUSED+GPS+NETWORK) et expose un flux continu (`rh_connect/location_stream`, également sur iOS `AppDelegate.swift`) avec fenêtre de convergence (3,5 s max / sortie rapide dès 2 fixes `≤ 10 m`), filtrage strict du cache (`< 8 s` et `≤ 10 m`, hors `NETWORK_PROVIDER` seul) et rejet des positions périmées ; côté Flutter (`presence_gps.dart`, `gps_moyenne.dart`), la pose 15 s tourne sur une session continue avec déduplication et rejet des sauts spatiaux aberrants, et le pointage préchauffe le GPS au scan du QR avec garde anti-éloignement (`> 15 m`) et au moins 1 mesure fraîche post-clic ; (2) **Site `EXTERIEUR`** : règle D-P01 / D-P37 inchangée (`précision ≤ rayon`, GPS obligatoire) ; (3) **Site `INTERIEUR` + QR `PAPIER`** : précision tolérée jusqu'à `max(rayon, 100 m)` (`presence.geofence.max-accuracy-interieur-metres`, plafond 100 m) pour accepter les fixes Wi-Fi/Fused en intérieur tout en vérifiant `distance ≤ rayon` ; (4) **Site `INTERIEUR` + borne écran dynamique (`ModeQr.ECRAN`, QR 30 s)** : accepté même si le signal GPS est bloqué ou trop imprécis en intérieur (le QR dynamique HMAC 30 s fait foi de présence physique ; si un fix GPS valide et précis est fourni, la distance `≤ rayon` reste vérifiée pour bloquer toute photo à distance). |
| **D-P39** (pointage des pauses — validé le 24/12/2026) | Le pointage supporte `DEBUT_PAUSE` et `FIN_PAUSE` en complément d'`ENTREE` et `SORTIE` (multiples paires `ENTREE`/`SORTIE` toujours acceptées). Une `ApplicationRunner` (`PointageTypeConstraintRunner`) met à jour la contrainte CHECK sur `presence_pointage.type`. Le temps travaillé net d'une journée = somme des segments de travail `ENTREE → SORTIE` moins les paires `DEBUT_PAUSE → FIN_PAUSE` incluses ; la 1ʳᵉ `ENTREE` et la dernière `SORTIE` restent les bornes de la journée. Une pause non fermée (`DEBUT_PAUSE` sans `FIN_PAUSE`) marque la journée `INCOMPLET` après clôture de fenêtre. Les pauses et `minutes_pause` sont exposées dans `TempsTravailDtos` (rétro-compatible). |
| **D-P40** (ouverture d'heures supplémentaires d'urgence — validé le 24/12/2026) | Un **`RO` / `RESPONSABLE`** (périmètre D-H03 strict) ou **`RH` / `ADMIN`** (jamais pour soi-même : `403 AUTO_VALIDATION_INTERDITE` / `HORS_PERIMETRE`) peut ouvrir une plage d'heures supplémentaires d'**urgence** (`est_urgence = true`, `plage_debut_ts`, `plage_fin_ts`) pour `1..50` collaborateurs **même après la fin des horaires normaux** (`PLAGE_DEJA_COMMENCEE` levée si `plage_fin_ts > maintenant`), durée `30 min` à `12 h`, pouvant franchir minuit. L'ouverture est **immédiatement `VALIDEE`** (y compris en mode workflow `MOTEUR` pour ne pas bloquer l'urgence), avec motif obligatoire (≥ 10 car.), audit 5 ans, badge « Urgence » et notification immédiate aux **RH** (`HEURES_SUP_URGENCE_OUVERTE`) ainsi qu'aux collaborateurs bénéficiaires. `FenetreHoraireService.evaluer` accepte les pointages dans ces plages d'urgence validées (géofence, QR et biométrie restent stricts). |
| **D-P41** (horaires spécifiques par collaborateur / gardien de nuit — validé le 24/12/2026) | Nouvelle table `presence_horaire_collaborateur` (`collaborateur_id`, `date_debut`, `date_fin`, `jour_semaine`, `heure_debut`, `heure_fin`, `tolerance_avant_minutes`, `tolerance_apres_minutes`, `actif`, audit). Lors du pointage (`FenetreHoraireService.evaluer`), l'horaire individuel actif du collaborateur à la date `d` (pouvant être de nuit, ex. `22:00–06:00` → `jourFin = d + 1`) prime sur `presence_horaire_site` ; repli automatique sur l'horaire du site si aucun horaire spécifique ne s'applique. Contrôle anti-chevauchement par collaborateur (`HORAIRES_CHEVAUCHANTS`). Les RH/ADMIN gèrent ces affectations ; DIRECTION et RO (périmètre D-H03) les consultent. |
| **D-P43** (moteur de règles métier dynamiques `TEMPS_TRAVAIL` dans `svc-workflow` — validé le 28/12/2026) | Nouveau type d'objet décisionnel sans instance **`TEMPS_TRAVAIL`** (« Temps de travail & Export », service propriétaire `svc-presence`, exclu de `types-ouverts`, `POST /internal/workflow/v1/instances` → `422 TYPE_OBJET_SANS_INSTANCE`) dans `svc-workflow`. Un modèle `TEMPS_TRAVAIL` versionné (brouillon / publication / retrait, journal 5 ans, RH/ADMIN en écriture, DIRECTION en lecture seule, bascule `HERITE` ↔ `MOTEUR`) porte un bloc **`regles_metier`** déclaratif (zéro script libre, validé statiquement par `DefinitionValidateur`) composé d'un mode d'évaluation (`PREMIERE_CORRESPONDANCE` par défaut ou `CUMULATIVE`), d'une liste ordonnée de règles `SI <condition> ALORS <actions>` (réutilisant l'arbre `Condition` / `EvaluateurCondition` sur les variables `regime_code`, `regime_mode`, `forfait_jours_mensuel`, `heures_hebdomadaires`, `est_forfait_jours`, `est_regime_defaut`, `direction`, `departement`, `service`, `qualification`, `affectation`) et d'actions par défaut (`actions_par_defaut` = `SINON`). Actions typées Phase 1 : `comptabiliser_jour_ferie` (booléen), `exporter_jour_ferie_excel` (booléen), `valeur_cellule_jf_exclu` (`VIDE` / `ZERO` / `RH` / `A`), `generer_heures_sup` (booléen), `seuil_jour_travaille_heures` (décimal 0–24), `inclure_dans_export_excel` (booléen), `observation_excel` (texte ≤ 120 car., neutralisé contre l'injection de formules). Exemple natif : comptabiliser et exporter `"JF"` uniquement pour `regime_code = CADRE_26J` (forfait 26 j) et l'exclure pour tous les autres régimes sans développement. Si un collaborateur non éligible au JF pointe réellement un jour férié, ses heures pointées restent comptées normalement (`TRAVAILLE`). Évaluation par lot en **1 seul appel interne** (`POST /internal/workflow/v1/regles-metier/TEMPS_TRAVAIL/evaluer-lot`, `X-Internal-Token` + `X-Societe-Id`), avec **non-blocage absolu** (repli transparent sur le calcul standard D-P31/D-P32/D-P36 en mode `HERITE` ou en cas d'indisponibilité de `svc-workflow`) et simulateur en direct (`POST /api/rh/v1/admin/workflow/versions/{vid}/simuler-regles`). |
| **D-P44** (moteur de règles applicatives BRMS unifié, extension `TEMPS_TRAVAIL`, promotion `POINTAGE` complet et Rule Studio — ADR `docs/adr/ADR-moteur-regles-applicatives-BRMS.md`, validé le 28/12/2026) | Généralisation data-driven du moteur de règles (`CatalogueReglesMetier`, `NatureTypeObjet` `CIRCUIT_VALIDATION` \| `REGLES_METIER`, actions typées `BOOLEEN` / `ENTIER` / `DECIMAL` / `TEXTE` / `LISTE` / `MULTI_LISTE` avec bornes, groupes et presets 1 clic, zéro script libre ni fonction SQL générée). Cache Caffeine `(societeId, objetType)` dans le PDP (`svc-workflow`) et les PEP (`svc-presence`, `svc-referentiel-rh`) invalidé en temps réel (< 50 ms) via le topic Kafka **`rh.workflow.regles.modifiees`**. **Lot R1** : (1) **`TEMPS_TRAVAIL`** enrichi de 4 actions : `inclure_jf_dans_jours_travailles` (ex. `21 j pointés + 1 JF = 22` pour le forfait 26 j avec formule Excel `=COUNTIF(...)+COUNTIF(...,"JF")` et colonne `JF` `=COUNTIF(...,"JF")` ; **Q1** : un JF tombant un jour de repos hebdomadaire reste `"RH"` et n'est jamais compté comme JF ouvré), `inclure_conge_dans_jours_travailles`, `plafond_mensuel_heures` (`1..350`), `mode_arrondi_heures_jour` (`AUCUN` / `QUART_HEURE_INF` / `QUART_HEURE_PROCHE` / `DEMI_HEURE_INF`) ; (2) **`POINTAGE`** promu en domaine de règles complet (100 % rétro-compatible avec les modèles `notifications_dynamiques` D-P27 via `PointageDefinitionAdaptateur`) portant 11 actions : `pauses_activees` (rejet serveur `422 PAUSE_DESACTIVEE` si désactivées, exposé dans `FenetreDuJourResponse.politique_pointage` et `GET /api/rh/v1/mobile/presence/politique-effective`), `pause_auto_deduite_minutes` (`0..240`), `seuil_pause_auto_heures` (`0..24`), `mode_calcul_journee` (`PAIRES_STRICTES` \| `PREMIERE_ENTREE_DERNIERE_SORTIE` \| `POINTAGE_UNIQUE_PRESENCE` — **Q2** : en pointage unique, la journée passe `COMPLET` dès la 1ʳᵉ entrée et crédite la durée horaire ou `heures_jour_reference`, surchargeable par `duree_journee_forfaitaire_heures`), `delai_grace_retard_minutes` (`0..180`), `notifier_ro`, `notifier_rh`, `notifier_types_pointage`, `notifier_uniquement_si_retard`, `canal_notification` ; (3) **Q4** : héritage par défaut des réglages de l'écran `Paramètres`, surcharge explicite dès qu'une règle active en mode `MOTEUR` définit une action ; (4) **Rule Studio web** (`rh-admin-web`) : séparation visuelle *Circuits d'approbation* (avec graphe interactif SVG `GrapheCircuitWorkflow`) vs *Moteur de Règles Métier*, éditeur `PanneauReglesMetier` et simulateur `PanneauSimulationRegles` 100 % pilotés par le catalogue (y compris simulation sur `POINTAGE`). **Lot R2** (livré le 29/12/2026) : `REGLES_DOCUMENTS` (FIFO strict / dérogation / libre, doublons, carence, SLA), `REGLES_CONGES` (préavis, rétroactif, PJ, durée max, découvert figé **Q3**) et adaptation dynamique de `PointageScreen` mobile Flutter 3.29.2. |
| **D-P45** (moteur de règles applicatives BRMS — Lot R3 : Dry-Run société, `REGLES_FORMATIONS`, `REGLES_EVALUATIONS` et Packs JSON signés — validé le 29/12/2026) | **1. Dry-Run Société (« Prévisualisation d'impact sur l'effectif réel »)** : nouvel endpoint `POST /api/rh/v1/admin/workflow/versions/{vid}/simuler-effectif` (`RH`/`ADMIN`/`DIRECTION`, lecture seule, sans modifier les données) qui récupère les attributs anonymisés de l'effectif actif via `GET /internal/referentiel/v1/workflow/population-simulation` (`X-Internal-Token` + `X-Societe-Id`, **sans jamais exposer le code/matricule**, noms complets uniquement), évalue en mémoire la version (brouillon ou publiée) et retourne la répartition par règle (`total_evalues`, `cle_regle`, `utilise_defaut`, `effectif`, `pourcentage`, `exemples_noms`). **2. Domaine `REGLES_FORMATIONS`** (M05, `svc-referentiel-rh`) : 12 variables (`origine` ∈ `{RESPONSABLE_OPERATIONNEL, CHEF_DEPARTEMENT}`, `cout_estime`, `duree_jours`, `nb_formations_annee`, attributs demandeur) et 5 actions (`anciennete_min_mois`, `plafond_cout_formation`, `max_formations_par_an`, `delai_carence_jours` calculé sur `creeLe` hors `REFUSEE`/`ANNULEE`, `justification_obligatoire`) appliquées en 4 phases hors `@Transactional` dans `DemandeFormationRhService.creer` (rejet `422` explicite). **3. Domaine `REGLES_EVALUATIONS`** (M07, `svc-evaluation`) : 10 variables (`type_campagne` + 9 attributs collaborateur enrichis sur `/actifs-evaluation` et `/fiche-evaluation`) et 5 actions (`eligible_campagne`, `anciennete_min_mois`, `seuil_alerte_orange`, `seuil_alerte_rouge`, `alerte_urgente_activee`) appliquées hors transaction / hors `FOR UPDATE` dans `EvaluationCampaignService.activerCampagne` (filtrage par lot) et `AlerteEcartService` (`detecter` / `recalculerSiNecessaire`), avec cache Caffeine + invalidation Kafka `rh.workflow.regles.modifiees` et variable Docker `EVALUATION_WORKFLOW_BASEURL`. **4. Import / Export de Packs de Règles signés SHA-256** : `GET /api/rh/v1/admin/workflow/packs/exporter` et `POST /api/rh/v1/admin/workflow/packs/importer` (`RH`/`ADMIN` uniquement, bouton import masqué pour `DIRECTION`), garde anti-DoS de 5 Mo avant désérialisation Jackson, canonisation récursive des clés et normalisation numérique (`6.0` ≡ `6`) avant vérification SHA-256 en temps constant (`MessageDigest.isEqual` → `400 PACK_CORROMPU`), validation atomique (`422 PACK_INVALIDE`) et import strictement en **`BROUILLON`** sans publication automatique ni bascule `MOTEUR`. |

### 14.3 Données d’un pointage

**Must** : collaborateur (JWT), type `ENTREE`/`SORTIE`, `server_ts`, GPS réel, site, distance, `device_id`, statut `VALIDE` / `REJETE_*`.

**Livré (D-P01 à D-P04)** : + précision GPS, indicateur position simulée, statut `VALIDE_MANUEL`.

**Livré (réglage INACTIVE par défaut)** : + score facial, résultat du contrôle du vivant, indicateur `verification_faciale` (`VERIFIEE` / `NON_CONSENTIE` / `NON_DISPONIBLE`) (D-P08, D-P10), HMAC d’intégrité payload (**Cible**). **Livré** également : statut d’enrôlement par collaborateur (D-P07, sans aucune donnée biométrique côté serveur).

**Livré (D-P11 à D-P16, 02/11/2026)** : statut `REJETE_HORS_HORAIRE` ; par site : horaire hebdomadaire + tolérances avant / après (historique tracé) ; demande d’heures sup (demandeur, bénéficiaires, site, dates, ouvertures avant / après, motif, statut, valideur, décision, motif de refus, origine « créée validée ») ; heures sup comptées par collaborateur / site / jour (minutes, référence de la demande, indicateur pointage incomplet). Conservation : comme les pointages (C-L-01) ; traces de décision, de création directe et de modification d’horaire : 5 ans (C-L-02).

**Cible (D-P21 à D-P26, 10/11/2026)** : demande de pointage manuel enrichie (distance, précision, rayon et mode QR figés, statut du refus, signaux de vigilance, plafond appliqué, échéance, commentaire du valideur, délai tentative → décision) ; statut de demande `EXPIREE`.

### 14.4 Exceptions

- GPS hors zone → `REJETE_HORS_ZONE` (Must) ; alerte RO = Should.
- QR expiré / révoqué / invalide → message clair + log (Must).
- GPS indisponible ou imprécis → rejet (Must) ; **pointage manuel validé par le responsable (D-P04)** si la position existe et que distance et précision sont ≤ 300 m (D-P21.a, D-P22, Cible) ; sans position, pas de pointage manuel ; fallback Wi-Fi = Cible.
- Faux GPS, QR invalide / expiré / révoqué, site inactif, emplacement absent, hors horaire → aucun pointage manuel possible (422 `POINTAGE_NON_RATTRAPABLE`, D-P21, Cible).
- Demande de pointage manuel non traitée 24 h après la tentative → `EXPIREE`, collaborateur et valideur notifiés (D-P23.b, Cible).
- 3 échecs faciaux consécutifs → alerte au responsable D-H03 + blocage 15 min (409 `POINTAGE_BLOQUE_VISAGE`) ; pointage manuel D-P04 toujours possible (**Livré**, D-P10).
- Visage non reconnu / vivant échoué / preuve faciale absente → `REJETE_VISAGE_NON_RECONNU` / `REJETE_VIVACITE` / `REJETE_VERIFICATION_FACIALE_ABSENTE` (**Livré**, D-P08).
- Consentement refusé ou retiré, appareil incompatible → QR + GPS « sans vérification faciale », visible RH (**Livré**, D-P10.4).
- Nouveau téléphone / réinstallation → `A_REENROLER`, déblocage RH obligatoire (**Livré**, D-P07.6).
- Pointage hors de la fenêtre horaire du site (tolérance et heures sup validées comprises) → `REJETE_HORS_HORAIRE`, fenêtre du jour affichée, pas de bouton « pointage manuel » proposé ; une demande D-P04 issue d’un autre rejet doit déclarer une heure dans la fenêtre (**Livré**, D-P12.a, D-P12.c).
- Jour devenu fermé ou site sans horaire → demandes d’heures sup annulées automatiquement pour ce jour (**Livré**, D-P11.d).
- Site sans horaire paramétré → aucun contrôle d’heure, comportement actuel (**Livré**, D-P11.b).

### 14.5 RGPD biométrie (vague face — Cible)

- Consentement recueilli à l’enrôlement (texte versionné, horodaté), révocable à tout moment depuis le profil (C-L-03, D-P07).
- Vecteur facial chiffré on-device ; ni photo ni vecteur au serveur, seulement score + résultat du vivant (C-L-04, D-P08).
- Le refus n’est pas pénalisant : pointage QR + GPS sans visage (D-P10.4).
- Au retrait du consentement ou au départ du collaborateur : vecteur effacé de l’appareil ; traces de consentement conservées comme audit (C-L-02). Formalités INPDP : C-L-07 (à confirmer par un juriste).
- Hors Must actuel : aucune biométrie traitée tant que le réglage D-P06 est INACTIVE.

---

## 15. M10 — Recrutement & ATS (cible)

- Publication de poste (depuis M06).
- Parsing CV (PDF), matching 0–100 %, ranking, écarts de compétences.
- Pipeline : Reçu → Présélection → Entretien → Offre → Embauché / Rejeté.
- Embauche → création automatique de fiche + compte (M00).
- Analytics : time-to-hire, conversion, sources.

**Non implémenté.**

---

## 16. M11 — Chatbot RH (cible)

- FAQ + historique des demandes (RAG) dans l’app mobile.
- Questions types : solde, statut de demande, procédures.
- Escalade humaine si échec.
- Analyse de sentiment des plaintes (priorisation).
- Transcription vocale (accessibilité).

**Non implémenté** (`svc-ia` absent du monorepo).

---

## 17. M12 — Tableaux de bord

**Cible RRH** : files en cours, plaintes ouvertes, formations planifiées, absentéisme, turnover, délai moyen, alertes (évaluations en retard, EPI périmés, formations non évaluées).

**Cible Direction** : effectifs par département, tendances de présence, budget formation, rapport mensuel PDF J+1.

**Cible IA prédictive** : absentéisme par unité, risque de départ, plan de formation recommandé.

**État actuel** : page d’accueil web avec **compteurs** (plaintes, demandes, documents en file, collaborateurs). Pas de KPI avancés ni d’export DG.

**D-T01 — Les compteurs d’accueil comptent ce qui est à traiter (recette UAT du 06/11/2026, ACC-1, choix par défaut).** Chaque carte affiche le même nombre que l’écran qu’elle ouvre, avec le même filtre : « Demandes à décider » = demandes M01 `EN_VALIDATION_RRH` (filtre « À décider » de l’écran Demandes) ; « Documents en file » = `EN_ATTENTE_FILE` + `EN_TRAITEMENT_RH` ; « Plaintes ouvertes » = statut ≠ `FERME` ; « Collaborateurs actifs » = statut `ACTIF`. Le clic ouvre l’écran avec ce filtre appliqué et visible. Même chiffres pour la DIRECTION (libellé « en attente RH » au lieu de « à décider », elle ne décide pas).

---

## 18. Notifications (transversal)

Canal unique Kafka `rh.notifications`, consommé par `svc-notification`.

| Type message | Effet |
|---|---|
| `EMAIL` | E-mail texte |
| `WEBSOCKET` | Push temps réel STOMP vers l’utilisateur |
| `BOTH` | Les deux |

Destinataire spécial `RH` : diffusion à **tous les comptes rôle RH**.

Événements métier typiques : demande reçue / validée / refusée / annulée, document disponible, nouvelle plainte, cycle d’évaluation, bienvenue compte.

**Contraintes** : JWT sur le handshake WebSocket ; reconnexion mobile avec backoff ; cloche de notifications sur web et mobile.

**D-NOT01 — Notifications conservées, lu / non lu (décision de l’utilisateur du 06/11/2026 ; constats M-91 Bloquant et ACC-6 ; lot 2 UAT, ticket 2G couplé à 2F ; contrainte C-NOT-01 ; Cible).** État relevé : `svc-notification` n’a pas de base ; une notification est poussée en STOMP puis perdue si le destinataire n’est pas connecté.
- a. **Conservation** : toute notification publiée de type `WEBSOCKET` ou `BOTH` est enregistrée **avant** l’envoi temps réel, **une ligne par compte destinataire** (adressage au compte, SCRUM-27). Destinataire `RH` : une ligne par compte de rôle RH actif **au moment de la publication** (un RH créé plus tard ne la reçoit pas). Une notification `EMAIL` seule n’est pas conservée. Une notification Kafka rejouée (même identifiant d’événement) ne crée pas de doublon (C-S-05).
- b. **Contenu conservé** : compte destinataire, titre, texte (tel qu’envoyé, déjà sans code ni identifiant, D-L01), type d’objet et identifiant de l’objet (champs structurés de 2F, nuls pour une notification sans objet), date de création (horloge serveur, Africa/Tunis à l’affichage), date de lecture (vide = **non lue**).
- c. **Liste « Mes notifications »** (cloche web de la Plateforme RH et écran mobile RH Connect) : seulement les notifications de l’appelant, plus récentes d’abord, 20 par page ; filtre « Toutes / Non lues » ; une non lue se distingue (pastille, texte en gras) ; date « jj/mm/aaaa hh:mm » (D-L01.c) ; état vide « Aucune notification » ; erreur réseau : message + « Réessayer ».
- d. **Compteur des non lues** sur la cloche (web) et l’icône de notification (mobile) : nombre exact jusqu’à 99, « 99+ » au-delà, masqué à 0 ; lu au serveur à la connexion et à chaque reconnexion WebSocket, augmenté à chaque notification reçue en temps réel, diminué après un marquage.
- e. **Marquer comme lu** : ouvrir (toucher, cliquer) une notification la marque lue puis ouvre l’objet (2F) ; action « Tout marquer comme lu » : marque lues toutes les notifications non lues de l’appelant créées **jusqu’à l’instant de la demande** (une notification arrivée pendant l’appel reste non lue). Opérations idempotentes : marquer une notification déjà lue → succès, date de lecture inchangée. Pas de confirmation (D-L03.a). Pas de retour à « non lu » ni de suppression par l’utilisateur (choix par défaut).
- f. **Rétention** (choix par défaut de l’architecte, ADR `docs/adr/ADR-UAT-lot2-fiches-detail.md`, à confirmer client) : **6 mois (180 jours)** après la date de création, lues ou non, puis purge automatique quotidienne (planificateur Africa/Tunis, durée en propriété). Une notification n’est ni une pièce RH ni un journal d’audit (les traces métier restent dans les historiques des objets, C-L-02) ; ne pas l’allonger sans décision client.
- g. **Anti-IDOR** : l’identité est le **compte lu dans le JWT** (claim `identifiant_utilisateur`), jamais un paramètre ni un en-tête ; aucun rôle (RH, ADMIN, DIRECTION compris) ne lit ni ne marque les notifications d’un autre compte. Identifiant de notification appartenant à un autre compte ou inexistant → **404** (même réponse, pour ne pas révéler l’existence) ; identifiant mal formé → 400 ; sans JWT → 401.
- h. **Rattrapage** : un utilisateur déconnecté au moment de la publication retrouve la notification, non lue, à sa prochaine connexion (objet de M-91).
- i. DIRECTION reçoit et lit ses propres notifications comme tout utilisateur ; marquer lu n’est pas une écriture métier (pas de 403).
- j. Les notifications envoyées avant la mise en service ne sont pas récupérables. Les nouveaux endpoints passent par la gateway (route publique avec JWT) ; le stockage dans `svc-notification` (ou ailleurs) est une décision d’architecte.

**D-T02 — RH Connect sans contenu fictif ni adresse en dur (recette UAT du 06/11/2026, choix par défaut à confirmer client).**
- a. (M-93) Écran « Actualités » retiré (voir § 8).
- b. (M-94) Profil : données **réelles** de `GET /api/referentiel/v1/collaborateurs/moi` (prénom **et** nom, matricule, poste, unité d’affectation, courriel) et responsable = même source que la carte « Mon responsable » de l’organigramme mobile (« Non renseigné » si absent). Compteur « Demandes en cours » = demandes M01 du collaborateur en `EN_VALIDATION_SUPERIEUR` ou `EN_VALIDATION_RRH` (même source que la liste « Mes demandes »). **Aucun solde de congés** affiché tant que le solde n’est pas spécifié (§ 23) : la carte « Jours congés » est retirée. *Révisé le 12/11/2026 : le solde est spécifié (§ 6.6) ; la carte revient avec le **solde disponible réel** (D-S04, jamais une valeur figée ni « 0 » faute de donnée, D-L01.f) et ouvre l’écran « Mon solde de congé ».* Les entrées sans action (« Informations personnelles », « Sécurité », « Notifications », « Aide & Support », crayon d’édition) sont retirées ; restent les entrées qui fonctionnent (dont la vérification faciale si elle est proposée, et la déconnexion).
- c. (M-01) Le bouton « Continuer en démo » n’existe que dans un build lancé avec `--dart-define=DEMO_MODE=true` ; absent par défaut, donc des builds Codemagic.
- d. (T-01) L’URL WebSocket est **déduite de l’URL de l’API** configurée (`API_BASE_URL`) : même hôte et même port, `wss` si l’API est en `https`, `ws` sinon, chemin `/ws`. Aucune adresse `localhost` en dur. Reconnexion avec attente croissante (1 s, 2 s, 4 s… plafonnée à 60 s).
- e. (M-13) « Mes heures sup » du collaborateur lit `GET .../heures-sup/moi` (D-P16.b, rôle `USER`) et non `.../demandes/moi/comptees` (réservé au demandeur RO). Une erreur (403, 5xx, réseau) s’affiche comme une erreur avec « Réessayer », **jamais** comme « aucune heure ».
- f. (M-25) Plus aucun libellé « max 4h » : 2 h partout (§ 6.3) ; le code mort du hub Demandes est supprimé ou aligné.

---

## 19. Contraintes

### 19.1 Métier

| ID | Contrainte |
|---|---|
| C-M01-01 | Autorisation de sortie ≤ **2 h** (SCRUM-40), hors solde de congés |
| C-M01-02 | Dates de fin ≥ dates de début (congé, mission) |
| C-M01-03 | Refus RO/RRH : motif obligatoire |
| C-M01-04 | Annulation demandeur seulement avant décision finale (statuts RO ou RRH) ; **exception D-S06.d (tranchée le 12/11/2026)** : congé `APPROUVEE` non commencé annulable **seulement par un RH / ADMIN autre que le demandeur** (motif 5–500), jamais par le demandeur (403) ; recrédit pour `ANNUEL` ; demandeur et valideur notifiés |
| C-SOL-01 | **D-S01 à D-S07 (12/11/2026)** : solde de congé `ANNUEL` seul, en jours ouvrés (lundi–vendredi hors jours fériés réglables), au 0,5 jour ; débité à l’approbation finale, recrédité à l’annulation d’un congé approuvé ; création et validations refusées (422 `SOLDE_INSUFFISANT`) au-delà du disponible ; solde acquis jamais négatif ; acquisition mensuelle le 1er (défaut 1,5 j), une par collaborateur et par mois |
| C-SOL-02 | **D-S05, D-S08 (12/11/2026)** : tout mouvement de solde est immuable et tracé (type, nombre, solde après, auteur JWT ou « Système », date, motif) ; ajustement manuel ou importé à motif obligatoire ; personne n’ajuste son propre solde |
| C-IMP-01 | **D-I01 à D-I11 (12/11/2026)** : import de collaborateurs ou de soldes par RH / ADMIN, `.xlsx` / `.csv` ≤ 10 Mo et ≤ 5 000 lignes, en-têtes reconnus par synonymes, aperçu sans écriture avec erreurs par ligne, seules les lignes sans erreur importées après revalidation serveur, journal 5 ans ; création ou mise à jour par matricule sans effacement ; profils RH / DIRECTION / ADMIN non importables |
| C-IMP-02 | **D-I14 à D-I26 (13/11/2026)** : champs d’import en liste fermée ; la RH règle en-tête, présence et ordre dans le modèle, exigence (facultatif / à la création / toujours) et synonymes ; matricule toujours obligatoire, prénom / nom / unité au moins à la création, solde toujours ; obligatoire ⇒ dans le modèle ; champ retiré du modèle toujours reconnu ; nom reconnu unique par type d’import (sans casse ni accents) ; modification tracée 5 ans, version optimiste ; analyse en cours figée |
| C-IMP-03 | **D-I27 à D-I41 (13/11/2026)** : la RH ajoute jusqu’à 30 champs personnalisés par type d’import (Texte, Nombre, Date, Liste), colonnes d’import aux mêmes réglages que les champs fixes ; collaborateurs = donnée de la fiche, soldes = donnée immuable du mouvement d’ajustement ; type figé dès la première valeur ; champ utilisé désactivé, jamais supprimé (aucune perte de valeur) ; valeur jamais effacée par l’import ; RH / ADMIN modifient sauf leur propre fiche, DIRECTION lit, collaborateur voit seulement ses champs marqués visibles ; journal des valeurs 5 ans ; formules neutralisées dans les fichiers produits |
| C-M01-05 | Validation 1er niveau limitée au **manager ACTIF du nœud** d’unité (snapshot) ; sinon skip vers RRH ; autre nœud / inactif → **403** |
| C-M01-06 | **Personne ne valide sa propre demande** (D-H03) : demande d’un manager de nœud → manager ACTIF du premier nœud ancêtre (sinon RRH) ; RH / ADMIN demandeur → étape RRH traitée par un **autre** RH / ADMIN ; tentative sur sa propre demande → **403** |
| C-M02-01 | File documents **FIFO** ; dérogation justifiée et tracée |
| C-M02-02 | SLA par type, échéance calculée à la soumission |
| C-M02-03 | **D-F06 (06/11/2026, choix par défaut)** : une seule demande ouverte (`EN_ATTENTE_FILE` / `EN_TRAITEMENT_RH`) par collaborateur et par type de document ; double → 409 `DEMANDE_DOCUMENT_DEJA_EN_COURS` ; pré-contrôle mobile `check-restriction`, jamais permissif en cas d’échec |
| C-M04-01 | Plainte interne ≠ externe (destinataires et auteurs) |
| C-M04-02 | Transitions de statut strictement séquentielles |
| C-M05-01 | Intégration au plan / refus : action RH ; annulation : demandeur |
| C-M07-01 | Une évaluation par collaborateur et par campagne |
| C-M07-02 | Le manager ne note qu’après l’auto-évaluation de la question |
| C-M07-03 | Passage étape technique : questions générales obligatoires complètes |
| C-M07-04 | Rouge (≥ 3 critères insuffisants) → plan d’action + escalade DG |
| C-M07-05 | **Cible (D-E04 à D-E09, 04/11/2026)** : écart d’étoiles collaborateur / RO par compétence technique (`evaluation_answer` des templates TECHNICAL) ≥ 2 ⇒ alerte d’écart (2 orange, 3 rouge, 4 urgente en tête de liste), une par évaluation, détectée à la validation du RO (bouton mobile D-E10), notifiée en temps réel aux RH (pas d’e-mail) ; la RH la clôt avec conclusion et commentaire, sans toucher aux notes ; personne ne traite une alerte qui le concerne. Périmètre, moment, granularité et visibilité tranchés par le client le 04/11/2026 |
| C-M07-06 | **D-E11 (06/11/2026, choix par défaut)** : activation manuelle d’une campagne seulement à partir de sa date de commencement (sinon 422 `CAMPAGNE_NON_COMMENCEE`) ; « Active » affiché uniquement pour le statut `ACTIVE` |
| C-M09-01 | **Vague Must** : pointage `VALIDE` = QR actif valide **et** GPS ≤ rayon du site (serveur, D-P01 : 20 m extérieur / 50 m intérieur par défaut, précision ≤ rayon, position non simulée) ; pas de partiel QR-sans-GPS. **Cible CDC (C-M09-01b)** : QR+GPS **puis** face on-device |
| C-M09-02 | **Livré, réglage INACTIVE par défaut (D-P06 à D-P10)** : réglage `verification_faciale` ACTIVE **et** collaborateur `ENROLE` ⇒ pointage `VALIDE` seulement si QR + GPS valides **et** vivant réussi (2 défis, 10 s) **et** score ≥ seuil (92 % défaut, 80–99 %) **et** appareil enrôlé ; 3 échecs consécutifs ⇒ blocage 15 min ; collaborateur `REFUSE` / `REVOQUE` / appareil incompatible ⇒ QR + GPS marqué « sans vérification faciale » |
| C-M09-03 | **Livré (D-P11 à D-P14, 02/11/2026)** : sur un site doté d’un horaire, un pointage `VALIDE` exige en plus d’être dans la fenêtre du jour [début − tolérance avant (0–90 min, défaut 60) ; fin + tolérance après], élargie par les heures sup validées (30 min à 4 h de chaque côté) ; sinon `REJETE_HORS_HORAIRE`. Heures sup comptées = temps pointé dans les plages validées, tolérance exclue, arrondi 15 min vers le bas ; aucune valeur de paie |
| C-M09-04 | **Livré (D-P17, 06/11/2026)** : temps de travail = somme des paires ENTREE / SORTIE (appariement D-P14.a, statuts `VALIDE` et `VALIDE_MANUEL`), par collaborateur × journée de travail × site, à la seconde puis tronqué à la minute ; pauses et orphelins non comptés ; période consultée ou exportée ≤ 31 jours ; RH / ADMIN, DIRECTION en lecture ; aucune valeur de paie ni d’absence |
| C-M09-05 | **Cible (D-P21 à D-P26, 10/11/2026)** : un pointage manuel n’est demandable que pour un refus hors zone / précision GPS / facial, avec position, distance et précision ≤ plafond (300 m par défaut, 100–1 000 m), dans les 2 h suivant la tentative ; heure et type = ceux de la tentative ; expiration 24 h après la tentative ; validation d’une demande signalée = commentaire obligatoire ; aucune coordonnée GPS affichée |
| C-ORG-01 | Collaborateur toujours rattaché à une unité ; matricule unique |

### 19.2 Légales / conformité

| ID | Contrainte |
|---|---|
| C-L-01 | Conservation pièces / données RH : **10 ans** (Tunisie) |
| C-L-02 | Journal d’audit immuable : **5 ans** |
| C-L-03 | RGPD : minimisation, droit à l’oubli, consentement biométrique révocable |
| C-L-04 | Données biométriques : **pas de photo** transmise au serveur au pointage ; traitement on-device |
| C-L-05 | Données IA / ML : **ne quittent pas le SI** (cible) |
| C-L-06 | Bulletins / attestations salaire : accès restreint, canal sécurisé |
| C-L-07 | **À confirmer par un juriste** — Biométrie M09 (Tunisie, loi organique 2004-63, INPDP) : formalité préalable auprès de l’INPDP (déclaration ou autorisation) avant activation D-P06 ; texte de consentement validé par le client et versionné (toute nouvelle version ⇒ reconsentement, D-P07.f) ; **conservation par défaut retenue par le client le 30/10/2026, à confirmer par le juriste** : score facial et indicateur `verification_faciale` = même durée que l’enregistrement de pointage (supprimés avec lui) ; traces de consentement (version, horodatage, acceptation / refus / retrait, déblocages RH) = durée d’emploi + **5 ans après le départ** (C-L-02) ; vecteur facial uniquement sur l’appareil, effacé au retrait du consentement, au déblocage d’un ré-enrôlement ou au départ (compte désactivé). **Risque de licence du modèle facial, à faire valider par le juriste avant la mise en production** : modèle V1 = **MobileFaceNet (Qualcomm AI Hub, poids sous Apache-2.0)**, mais entraîné sur **MS-Celeb-1M**, jeu de données retiré par Microsoft en 2019 et réservé à la recherche ; la licence des poids ne règle pas la question des données. Parade : moteur **interchangeable** (version du modèle envoyée et stockée avec chaque enrôlement et pointage, calibrage lié à la version) ; en cible, licence commerciale ou modèle entraîné sur des données sous licence. Réglage D-P06 maintenu INACTIVE tant que non validé (garde-fou de procédure, D-P06.c) |

### 19.3 Sécurité

| ID | Contrainte |
|---|---|
| C-S-01 | Tous les clients → **gateway unique** ; services internes non exposés |
| C-S-02 | JWT + RBAC ; back-office ≠ rôle `USER` seul |
| C-S-03 | Sessions API **stateless** |
| C-S-04 | Chiffrement données sensibles (cible AES-256) |
| C-S-05 | Idempotence des opérations critiques / événements Kafka |
| C-S-06 | Token interne pour appels service-à-service (notifications → identité) |

### 19.4 Non-fonctionnelles (cibles CDC)

| Catégorie | Cible |
|---|---|
| Temps de réponse API | &lt; 300 ms au P95 |
| Chargement écran mobile | &lt; 2 s en 4G |
| Disponibilité | 99,5 % |
| Push | &lt; 5 s |
| Inférence chatbot | &lt; 3 s |
| Accessibilité web / mobile | WCAG 2.1 AA |
| Offline mobile | File locale + synchro |
| Pagination listes | 20–50 éléments par défaut |
| Rétention GED | S3 / MinIO compatible |

### 19.4 bis Lisibilité, navigation et paramétrage (recette UAT du 06/11/2026, choix par défaut)

| ID | Contrainte |
|---|---|
| C-UX-01 | **D-L01** : aucun identifiant technique ni code brut affiché (web, mobile, CSV, notifications) ; formats français ; noms et libellés résolus par le serveur |
| C-UX-02 | **D-L02** : numéro lisible unique et immuable pour chaque demande (`DEM-`, `DOC-`, `FOR-`, `HS-`, `PM-`, `PLT-`) |
| C-UX-03 | **D-N01 / D-N02** : toute entité a une page de détail avec URL propre ; tout nom affiché mène à sa fiche ; droits de lecture inchangés |
| C-UX-04 | **D-L03 (tranché le 06/11/2026)** : toute action à effet (archiver, clôturer, terminer, désactiver, supprimer, valider / approuver, refuser, annuler, révoquer, régénérer, débloquer, prendre en charge) passe par une fenêtre « Êtes-vous sûr ? » qui nomme l’action et l’élément (nom ou numéro lisible), boutons « Annuler » (aucun appel serveur) et verbe de l’action ; motif obligatoire saisi dans la même fenêtre ; web et mobile |
| C-UX-05 | **D-N01.b (tranché le 07/11/2026)** : dans tous les tableaux web, nom de collaborateur ou référence lisible → grande modale à onglets (liens croisés avec « Retour », Échap, focus piégé et rendu, états par onglet, aucun UUID) + bouton « Ouvrir la fiche complète » vers la page à URL propre ; droits inchangés, Plaintes jamais pour DIRECTION |
| C-UX-06 | **D-N03 (tranché le 07/11/2026)** : menu web dans l’ordre Accueil, Pointage ▸, Collaborateurs ▸, Demandes administratives, Documents administratifs, Paramétrage ▸, Formations, Évaluations, Plaintes (RH, ADMIN) (ordre révisé le 09/11/2026) ; groupes repliables, entrée active surlignée, tiroir sous 768 px, entrées masquées selon le rôle |
| C-NOT-01 | **D-NOT01 (06/11/2026)** : toute notification temps réel est conservée par compte destinataire, lue / non lue, consultable dans « Mes notifications » (web et mobile) avec compteur des non lues ; rétention 6 mois / 180 jours (choix par défaut) ; chacun ne lit que les siennes (identité JWT, 404 sinon) |
| C-PAR-01 | **D-R01 / D-R02** : un code de comportement (statut, transition, type piloté par une règle) n’est ni créé ni supprimé par paramétrage ; une valeur utilisée se désactive, ne se supprime pas ; toute modification de paramètre est tracée 5 ans |

### 19.5 Techniques / architecture (cadre de réalisation)

- Java 21, Spring Boot 3, PostgreSQL par service (pas de JOIN inter-services).
- Découverte Eureka, gateway Spring Cloud, Kafka, Redis, WebSocket STOMP.
- Mobile : Flutter, Riverpod, go_router, Dio, stockage sécurisé.
- Web : React + TypeScript, TanStack Query / client API centralisé.
- Un service = une base ; communication asynchrone par événements.
- Secrets hors dépôt (variables d’environnement).

### 19.6 Organisationnelles

- Le SIRH **ne calcule pas encore la paie** : attestations de salaire et bulletins restent manuels ou futurs. Le solde de congé annuel est tenu dans le SIRH depuis le besoin du 12/11/2026 (§ 6.6), alimenté par acquisition mensuelle, import et saisie RH.
- Multi-sites (pointage) : chaque site a ses bornes QR et son rayon GPS.
- Langue UI : français (i18n : cible ultérieure).

---

## 20. Parcours utilisateurs synthétiques

### Collaborateur (journée type)

1. Se connecte (matricule).
2. Consulte l’accueil : raccourcis Pointage, Congés, Documents, Formations, Plaintes, Évaluations, Organigramme, Autorisation (Actualités retirées le 06/11/2026, D-T02.a).
3. Dépose une demande ; suit le workflow ; reçoit une notification à chaque étape.
4. Pendant une campagne : complète l’auto-évaluation (général puis compétences), valide.
5. Consulte l’organigramme pour identifier son manager / son unité.

### RO / manager de nœud

1. File « à valider » : demandes M01 dont il est le **manager ACTIF du nœud** (snapshot) — pas les demandes des sous-unités dont il n’est pas le manager direct.
2. Approuve ou refuse (motif). Un JWT `RO` d’un autre nœud → **403**.
3. Peut créer une plainte externe et une demande de formation pour son unité / ses collaborateurs.

### RH (back-office)

1. Accueil : volumes plaintes, demandes, documents en file, effectif.
2. Traite la file documents (FIFO ou dérogation justifiée).
3. Approuve les congés / missions après le RO.
4. Intègre les formations au plan annuel.
5. Suit les plaintes (statut + journal).
6. Maintient collaborateurs, unités, organigramme (managers).
7. Construit templates, lance / active des campagnes d’évaluation, suit les scores et couleurs d’alerte.
8. Gère les **sites de pointage** (génération / téléchargement QR, consultation pointages) ; pose GPS site depuis mobile RH/ADMIN.

---

## 21. Hors périmètre immédiat

- Calcul et versement de **paie**, déclarations sociales automatiques.
- Signature électronique qualifiée (eIDAS) — prévue en phase ultérieure.
- Application iOS store-ready distincte (Flutter couvre iOS, publication non traitée ici).
- Multi-langue, multi-société / multi-tenant.
- GED complète (versioning, droits fins par document) — M03.
- Services dédiés absents du monorepo : `svc-demandes`, `svc-formation`, `svc-plainte`, `svc-epi`, `svc-document`, `svc-ia`, `svc-recrutement` (M01–M05 concentrés dans `svc-referentiel-rh` ; M07 = `svc-evaluation` ; M09 Must = **`svc-presence`**).

---

## 22. Hypothèses

1. Un agent a **une** unité d’affectation principale à un instant T.
2. Valideur M01 = **manager ACTIF du nœud** d’affectation (1 niveau puis RRH) ; `superieur` fiche = dérivé **synchronisé** depuis ce manager (Should H3) — pas une chaîne N+1→N+2.
3. Le login est le **matricule**.
4. Les types de congés métier sont un **catalogue fermé** de 5 codes (`ANNUEL`, `MALADIE`, `MATERNITE`, `SANS_SOLDE`, `AUTRE`) — PJ obligatoire pour maladie/maternité ; une liste administrable RH reste une évolution future. *Révisée par D-R08 (06/11/2026, Cible, lot 3 UAT) : types de congé administrables par la RH, `ANNUEL` système, PJ toujours obligatoire pour maladie / maternité.*
5. L’intégration paie fournira soldes et données d’attestations salaire / bulletins. *Révisée le 12/11/2026 (§ 6.6, D-S01 à D-S14) : le solde de congé annuel est tenu dans le SIRH (acquisition mensuelle, décompte M01, ajustements et import RH) ; la future paie le lira, elle ne le fournira pas.*
6. Pointage Must (QR 90 j + géofence 50 m via `svc-presence`) = engagement de **recette anti-domicile**. TOTP 5 min, face/liveness, HMAC intégrité payload CDC = **pas** encore engagement de recette.
7. Les modules M06, M08, M10, M11 sont du **backlog produit**, pas du périmètre de recette actuel.

---

## 23. TODO / dettes fonctionnelles à trancher

- [x] Catalogue unique `profil_acces` ↔ JWT (6 valeurs ; RO ≠ RESPONSABLE ; organigramme ne mute plus le profil).
- [x] Sync JWT à chaque changement de `profil_acces` (story 2 — Kafka `MAJ_ROLES`).
- [x] Filtrer la Plateforme RH sur JWT `RH` \| `DIRECTION` \| `ADMIN` + Direction lecture (story 4).
- [x] Valideur M01 = manager ACTIF du nœud + snapshot + 403 (story 3 — backend + mobile file).
- [x] M07 RBAC + anti-IDOR (story 5 — backend `svc-evaluation` ; claim JWT collaborateur reste une dette).
- [x] Vague hiérarchie (avant story 7) : UX organigramme pro (H1), clarté règles structure≠chaîne (H2), sync `superieur` (H3 Should) — voir `docs/sirh_hierarchie_vague.md`. Multi-niveaux M01 = Cible (H4, gate RH).
- [x] Vague évaluations M07 Must E1–E5 : annuelle+semestrielle ; matching `famille_metier`×`niveau_seniorite` ; templates par profil ; notif + rubrique mobile — voir `docs/sirh_evaluations_vague.md`. Trimestriel / note RH 3ᵉ voix / PDF+S3 = hors Must.
- [x] FIFO documents M02 (C-M02-01) : clôture de la tête de file sans fausse dérogation ; exception hors ordre avec justification obligatoire — voir `docs/sirh_fifo_documents_vague.md`.
- [ ] Aligner TTL JWT réel (1 h) sur la cible CDC (15 min + refresh 7 j).
- [x] Spécifier les types de congés et pièces jointes obligatoires (story 7 — catalogue fermé 5 valeurs ; PJ `MALADIE`/`MATERNITE` ; validation serveur).
- [x] Spécifier le solde de congés (en attendant la paie : saisie RH ? import ?) — spécifié le 12/11/2026 : § 6.6, D-S01 à D-S14, C-SOL-01, C-SOL-02 ; import des collaborateurs § 5.5, D-I01 à D-I12, C-IMP-01 ; fiche `docs/jira/fiche_soldes_import.md`.
- [ ] Soldes de congé et import (12/11/2026) — **choix par défaut à faire confirmer par le client** (les points tranchés par l’utilisateur ne sont pas rediscutés : jours ouvrés et demi-journées, `ANNUEL` seul, acquisition mensuelle réglable défaut 1,5, débit à l’approbation et recrédit à l’annulation, solde négatif refusé, import création + mise à jour, case comptes décochée, 10 Mo / 5 000 lignes) :
  - jours fériés : principe **confirmé par l’utilisateur le 12/11/2026** (liste réglable dans Paramètres, amorcée avec les 8 fêtes civiles à date fixe, fêtes religieuses saisies chaque année par la RH) ; reste seulement à **vérifier les dates de la liste initiale** (D-S02) ; le pointage reste sans jours fériés ;
  - solde initial 0 à la mise en service, première acquisition le 1er du mois suivant ; demandes antérieures à la mise en service jamais décomptées (D-S06.g, D-S10) ;
  - réservé = demandes en cours, disponible = acquis − réservé, contrôle à la création et à chaque validation ; aucune anticipation des acquisitions futures (D-S04, D-S06.f) ;
  - annulation d’un congé approuvé : **tranchée par l’utilisateur le 12/11/2026** (RH / ADMIN autre que le demandeur seulement, motif 5–500, demandeur et valideur notifiés, jusqu’à la veille du premier jour) ; reste à confirmer : aucune interruption d’un congé commencé (ajustement à la place) (D-S06.d) ;
  - chevauchement de deux congés refusé (409) (D-S06.e) ;
  - acquisition sans prorata d’embauche, rattrapage dans le mois seulement, aucune pour un archivé, pas de notification (D-S07, D-S13) ;
  - ajustement : écart ou nouveau solde, ±365, motif 5–500, jamais le sien, notification au collaborateur (D-S08) ;
  - import des soldes en **valeur absolue** (solde acquis cible) qui crée un ajustement de la différence, motif global obligatoire (D-S09) ;
  - aucun plafond, report ni expiration ; règle légale tunisienne de congé annuel (droit par mois, report, fractionnement) **à confirmer par un juriste** (D-S11) ;
  - le responsable voit le disponible du demandeur seulement sur la demande à décider, pas de liste d’équipe (D-S12) ;
  - import collaborateurs : seules les lignes sans erreur importées (pas tout ou rien), cellule vide n’efface rien, unité par code puis libellé, colonne supérieur ignorée (dérivée du manager), profils RH / DIRECTION / ADMIN non importables, mot de passe généré envoyé par courriel, fichier non conservé, analyse valable 30 min (D-I03 à D-I10).
- [ ] Soldes et import, précisions du 12/11/2026 après relecture du testeur (Q1 à Q28, D-S07.a à d, D-S15, D-I13, réponses dans `docs/jira/relecture_testeur_soldes_import.md`) — choix par défaut à confirmer client : contrôle des validations sur l’acquis seul (première approuvée servie) ; éligibilité à l’acquisition évaluée au 1er (fiche existante ce jour-là) et N figé au premier passage du mois ; rejet à la confirmation des lignes modifiées depuis l’aperçu ; analyse d’import conservée 30 min après la dernière action, visible par son seul auteur ; historique des imports lisible par DIRECTION ; jours fériés amorcés chaque année (8 fêtes civiles), libellé non unique ; accord « 1,5 jour ».
- [ ] Architecte (soldes et import, 12/11/2026) : annexe d’API (chemins, champs, énumérations, forme des erreurs) avant la recette ; horloge injectable, déclenchement manuel de l’acquisition par `/internal` et délai d’expiration des analyses réglable pour la recette (D-S07.d) ; taille de requête ≥ 11 Mo et 413 en JSON sur gateway et nginx (D-I13.h) ; date de création de la fiche pour l’éligibilité D-S07.a ; stockage temporaire des analyses ; verrou unique des imports.
- [ ] Dette (D-S15.h) : protéger contre l’injection de formule les exports CSV existants (heures sup, temps de travail, pointages).
- [ ] Import (12/11/2026) : créer le compte d’accès d’une fiche importée sans compte (bouton « Créer le compte » sur la fiche) = besoin séparé, la création manuelle actuelle créant toujours le compte (§ 5.4) ; liste des synonymes d’en-têtes administrable = évolution future (**spécifiée le 13/11/2026** : § 5.5 bis, D-I14 à D-I26).
- [ ] Champs de l’import paramétrables (13/11/2026, fiche `docs/jira/fiche_import_champs_parametrables.md`) — les quatre réglages (colonnes et ordre du modèle, obligatoire / facultatif avec matricule toujours obligatoire, synonymes, en-têtes) sont **tranchés par l’utilisateur** ; **choix par défaut à faire confirmer par le client** : liste des champs fermée (D-I14) ; trois niveaux d’exigence, soldes sans « à la création » (D-I15) ; verrous prénom / nom / unité au moins à la création, solde toujours, courriel jamais en dessous de la règle des comptes (D-I16) ; obligatoire ⇒ dans le modèle (D-I17) ; champ retiré du modèle toujours reconnu et importé (D-I19) ; ancien en-tête gardé comme synonyme, en-tête commençant par `=`, `+`, `-`, `@` refusé (D-I20) ; synonymes par défaut désactivables et non supprimables, 30 par champ, unicité parmi les noms actifs, types d’import indépendants (D-I21) ; réinitialisation complète qui supprime les synonymes de la RH (D-I22) ; DIRECTION lit le paramétrage et son journal (D-I24) ; analyse en cours figée (D-I25) ; case « Retenir comme synonyme » dans l’assistant (D-I26). Évolutions possibles non demandées : désactiver un champ pour qu’il ne soit jamais importé ; marquer les colonnes obligatoires dans le modèle (astérisque) ; nouveaux champs importables (**spécifiés le 13/11/2026 sous forme de champs personnalisés**, § 5.5 ter).
- [ ] Champs personnalisés (13/11/2026, § 5.5 ter, D-I27 à D-I41, fiche `docs/jira/fiche_import_champs_parametrables.md` partie 2) — **tranché par l’utilisateur** : champs créés par la RH dans Paramètres et colonnes de l’import avec les mêmes réglages ; types Texte, Nombre, Date, Liste ; fiche web (lecture, modification RH tracée), filtre et export CSV, mobile en lecture (« Mon dossier ») ; portée collaborateurs et soldes. **Choix par défaut à faire confirmer par le client** :
  - code technique généré et immuable, libellé modifiable, finalité obligatoire (D-I28) ;
  - règles par type : texte ≤ 500 caractères (défaut 100) ; nombre 0 à 4 décimales jamais arrondi, bornes ±999 999 999 ; date sans heure, 1900–2100 par défaut ; liste à choix unique, 100 valeurs au plus, valeur utilisée désactivée et non supprimée (D-I29) ;
  - type figé dès la première valeur, règles modifiables sans effet sur les valeurs existantes (D-I30) ; 30 champs par type d’import (D-I31) ;
  - désactivation sans perte, suppression seulement si jamais utilisé (D-I32) ;
  - exigence valable à l’import seulement ; champs facultatifs sur la fiche, à la création manuelle et à l’ajustement manuel (D-I33) ;
  - unicité commune avec les champs fixes ; la réinitialisation ne supprime aucun champ personnalisé (D-I34) ;
  - pas d’interdiction automatique des données sensibles : case de confirmation et finalité obligatoires (D-I35) — **à valider par le juriste** (loi organique 2004-63, INPDP) ;
  - invisible pour le collaborateur par défaut ; aucune visibilité pour le responsable (D-I36) ;
  - RH / ADMIN ne modifient jamais leurs propres valeurs (fiche ni import) ; DIRECTION lit et exporte (D-I37) ;
  - **soldes** : valeurs portées par le mouvement « Ajustement » (import ou saisie), immuables, visibles dans l’historique des mouvements et leur export ; ligne d’import « Inchangé » = valeurs non enregistrées, avec avertissement ; rien sur acquisitions, congés pris, recrédits (D-I38) ;
  - valeur jamais effacée par l’import (D-I38) ; journal des valeurs 5 ans (D-I39) ;
  - export CSV de la liste des collaborateurs créé par ce lot (il n’existait pas), colonnes fixes + champs actifs (D-I40).
  - Questions ouvertes (non bloquantes) : rectification demandée par le collaborateur depuis RH Connect ; visibilité de certains champs pour le responsable ; type Oui / Non natif et multi-choix ; durée de conservation et purge des valeurs d’un champ désactivé (droit à l’oubli).
  - Architecte : stockage (colonne JSON indexée ou table de valeurs) compatible avec le filtre serveur paginé et l’immuabilité des mouvements ; version optimiste des valeurs d’une fiche ; contrat d’API en annexe de l’ADR ; performance de l’import (5 000 lignes × 30 champs ≤ 10 s, D-I13.k).
- [ ] Brancher M03 (notes + accusé de lecture) sur un vrai backend.
- [x] Vague M09 Must QR+géofence : `svc-presence` + BO téléchargement QR + mobile scan/GPS RH — voir `docs/sirh_pointage_qr_vague.md` / spec / ADR. Face + consentement RGPD = vague suivante.
- [ ] Évaluations formation chaud/froid (schedulers M05.B / M05.C).
- [ ] PDF + S3 pour missions, documents, évaluations.
- [ ] Fermeture auto des plaintes à J+30.
- [ ] Dashboard Direction (M12) et rapport mensuel.
- [ ] Consentement biométrique et politique RGPD opérationnelle avant go-live **vague face** M09 (C-M09-01b).
- [x] Règles de la vague reconnaissance faciale M09 tranchées par le client le 30/10/2026 : D-P06 à D-P10, C-M09-02 (§ 14.2 bis). Livré le 30/10/2026 (SCRUM-43 à SCRUM-47), réglage INACTIVE par défaut.
- [x] Précisions de règle M09 face après relecture testeur SCRUM-43 à 47 (30/10/2026) : D-P06.a à D-P10.b (§ 14.2 bis), matrice § 4.2, conservation par défaut C-L-07.
- [ ] C-L-07 : faire confirmer par un juriste la formalité INPDP, valider le texte de consentement versionné et **confirmer** les durées de conservation par défaut (score = durée du pointage ; consentement = emploi + 5 ans), avant d’activer D-P06.
- [x] Règles horaires par site et heures supplémentaires M09 tranchées par le client le 02/11/2026 : D-P11 à D-P16, C-M09-03 (§ 14.2 ter), matrice § 4.2. Livré le 02/11/2026 (SCRUM-48 à SCRUM-51).
- [ ] Temps de travail M09 (D-P17, § 14.2 quater, besoin du 05/11/2026) : choix par défaut à faire confirmer par le client (rattachement après minuit à 16 h sur site sans horaire, troncature à la minute, pas de colonne heures sup, période 31 jours, 7 jours par défaut, DIRECTION autorisée à exporter, filtre d’unité sur l’affectation actuelle). Vue mobile collaborateur / RO à prévoir dans un lot ultérieur.
- [ ] Heures sup : plafond légal journalier / hebdomadaire et éventuelles majorations (Code du travail tunisien) **à confirmer par un juriste** avant d’ajouter un plafond ou une alerte ; aucun plafond appliqué en attendant (hors bornes D-P13 : 4 h max de chaque côté).
- [ ] Hors périmètre D-P11 à D-P16, à trancher plus tard : jours fériés, ouverture exceptionnelle d’un jour fermé, équipes multiples par site, rattachement collaborateur → site, demande récurrente.
- [x] Alertes d’écart M07 (D-E04 à D-E09) : Q1 à Q4 tranchées par le client le 04/11/2026 (option A partout), validation RO sur mobile (D-E10) et absence d’e-mail tranchées le même jour ; fiche `docs/jira/fiche_M07_alertes_ecart.md`, 4 tickets.
- [ ] M07 dette : voie héritée `skill_answer` / `technical_question` / `SkillLevel` vide et non utilisée par l’alerte (source = `evaluation_answer` TECHNICAL, D-E04) ; sa contrainte CHECK `skill_answer_niveau_*_check` n’accepte que DEBUTANT / INTERMEDIAIRE / AVANCE / EXPERT (SUPERVISE et AUTONOME rejetés) : supprimer la voie ou corriger la contrainte.
- [ ] Sécurité : `/internal/users/by-role` est `permitAll` dans svc-identite-acces (utilisé par D-E07) : à protéger par `X-Internal-Token` (architecte).
- [ ] M07 : les notes (générales et techniques) restent modifiables après validation (contrôles d’appartenance vides dans `EvaluationWorkflowService`) ; décider s’il faut les verrouiller (D-E06.c en tient compte en attendant).
- [ ] Lot 0 de la recette UAT du 06/11/2026 (fiche `docs/jira/fiche_lot0_uat.md`) : D-F06, D-E11 à D-E14, D-H05, D-P18, D-T01, D-T02 sont des **choix par défaut à faire confirmer par le client**, en particulier la restriction des documents (D-F06 : un seul type ouvert à la fois, tous types), le refus d’activer une campagne avant sa date (D-E11), les libellés « Conforme / Vigilance / Plan d’action requis » (D-E12.b) et le retrait de l’écran Actualités (D-T02.a).
- [ ] Identité du client à clarifier : l’en-tête de ce document indique « AGUA — Service d’assainissement » (familles métier de chantier / assainissement), alors que le produit s’appelle RH-Évènement et que l’acheteur de la recette UAT juge ce vocabulaire hors activité événementielle (P02, COL-5). Conditionne le domaine des courriels de démo et le catalogue des familles métier.
- [ ] Contrôle « un collaborateur manage au plus un nœud » : non exigé à ce jour (D-H05) ; à trancher par le client.
- [ ] Lot 1 de la recette UAT (fiche `docs/jira/fiche_lot1_uat.md`) : choix par défaut à faire confirmer par le client : format des numéros lisibles `DEM-AAAAMM-NNNN` et reprise des existants (D-L02) ; intitulé du rôle dérivé du type de nœud et libellés des profils (D-H06) ; glossaire « RH » / « responsable » à l’écran (D-L01.e).
- [ ] Lot 2 de la recette UAT (fiche `docs/jira/fiche_lot2_uat.md`) : choix par défaut à faire confirmer par le client : définition du retard (début d’horaire, délai de grâce 0, horaire en vigueur à la date, pas de calcul d’absence, aucune notification) (D-P19) ; le valideur D-H03 voit sur mobile la présence et les retards de son équipe sur 31 jours, fiche annuaire pour tous, pas d’évaluation ni de plainte dans la fiche d’équipe (D-N02) ; notes du responsable visibles par le collaborateur seulement après `VALIDEE` (D-E15) ; fusion de l’écran Unités dans l’organigramme ; rétention de 6 mois (180 jours) des notifications, pas de retour à « non lu » ni de suppression par l’utilisateur (D-NOT01.e, f).
- [x] Décisions de l’utilisateur du 06/11/2026 (recette UAT) : DIRECTION voit toute la fiche 360°, courriels compris, **sauf les plaintes** réservées aux RH (D-N01.a, constat DG-2, remplace « plaintes comprises ») ; persistance des notifications ajoutée au lot 2, ticket 2G (D-NOT01, C-NOT-01, constats M-91 et ACC-6) ; Paramètres : RH et ADMIN mêmes droits d’écriture, DIRECTION lecture seule (D-R02.i, ADM-1) ; confirmation « Êtes-vous sûr ? » nommant l’élément avant toute action à effet, web et mobile (D-L03, C-UX-04, Q4).
- [x] Q13 tranchée par l’utilisateur le 06/11/2026 : plaintes réservées aux RH et ADMIN **partout** (menu, liste, fiche, suivi, API : 403 pour DIRECTION), sauf les propres plaintes d’un membre de la DIRECTION sur mobile (D-N01.a, `PLAINTES_LECTURE`).
- [x] Décisions de l’utilisateur du 07/11/2026 (recette UAT, lot 2, ticket 2D / SCRUM-72) : dans tous les tableaux web, un clic sur un nom ou une référence ouvre une grande modale à onglets avec « Ouvrir la fiche complète » (D-N01.b, C-UX-05) ; menu de la Plateforme RH par ordre d’usage avec sous-menus Pointage, Collaborateurs, Paramétrage (D-N03, C-UX-06).
- [ ] Choix par défaut D-N01.h à confirmer (07/11/2026) : modale sans bouton d’action ; pas d’entrée dans l’historique du navigateur à l’ouverture ; largeur ≥ 80 % dès 1024 px, plein écran sous 768 px.
- [ ] **Q14 (07/11/2026)** : source de l’onglet « CV / documents » de la modale collaborateur. Le référentiel n’a ni champ CV ni pièce rattachée à la fiche collaborateur (seules les plaintes ont des pièces jointes, et les demandes de documents une référence de livrable) ; M10 « matching CV » et la GED sont en cible. À trancher : (a) ajouter un dépôt de CV / pièces sur la fiche (nouveau besoin, stockage S3 / MinIO, conservation C-L, droits) ; (b) l’onglet montre seulement les documents délivrés (livrables M02) ; (c) onglet absent tant qu’il n’y a pas de source. Recommandation : (c) au lot 2, (a) comme besoin séparé. Aucun CV fictif ne doit être affiché (D-L01.f).
- [ ] **Q15 (07/11/2026)** : le menu D-N03 garde une entrée « Organisation » sous Paramétrage alors que la fiche lot 2 (UNI-2, choix par défaut) fusionne l’écran Unités dans l’organigramme et redirige `/app/unites`. Recommandation : la décision explicite du 07/11 prime ; l’entrée « Organisation » ouvre l’écran actuel des unités et la redirection est suspendue jusqu’à réponse du client.
- [ ] **Q16 (07/11/2026)** : l’onglet « Vérification faciale » de l’écran des sites n’est pas cité dans le sous-menu Pointage. Par défaut il reste un onglet accessible depuis « Sites et bornes » ; à confirmer (ou ajouter une sous-entrée).
- [ ] Choix par défaut de l’architecte (ADR `docs/adr/ADR-UAT-lot2-fiches-detail.md`) à faire confirmer : ADMIN garde l’accès aux plaintes (D-N01.a) ; rétention des notifications **6 mois (180 jours)** (D-NOT01.f).
- [ ] Lot 3 de la recette UAT (fiche `docs/jira/fiche_lot3_uat.md`) : choix par défaut à faire confirmer par le client : statuts non créables ni supprimables (libellé, aide, couleur, ordre seulement) (D-R03) ; niveaux d’alerte à seuil 1–4, 4 actifs au plus, seuils appliqués aux détections postérieures (D-R04) ; bulletin de paie et attestation de salaire laissés actifs (recommandation : les désactiver) (D-R05) ; codage couleur recalculé à la lecture avec le seuil courant (D-R06). (Droits RH / ADMIN tranchés le 06/11/2026 : mêmes droits, D-R02.i.) Restent à rouvrir avec le client s’il le souhaite : pas de 15 min des tolérances (D-P11), ouvertures d’heures sup (D-P13), jours fériés, catégories de plaintes, motifs de refus prédéfinis, bornes des appréciations.
- [ ] Architecte (lots 2 et 3 UAT) : résolution des noms entre services sans N+1 et avec cache ; endpoint interne « valideur D-H03 » pour les fiches d’équipe ; horaire en vigueur à une date (D-P19.b) ; charge utile structurée des notifications ; ADR du paramétrage (tables par service, conversion des enums stockés `NiveauAlerte`, `ConclusionAlerteEcart`, `TypeConge`, `TypeDocumentAdministratifDemandeRh`, `NiveauSeniorite`, contraintes CHECK des runners, cache et invalidation ≤ 1 min, version optimiste, journal).
- [ ] Mise en page tablette 1024 px (TRV-5, EVA-16, PTG-5, TPS-5) et tableau de bord par rôle (ACC-2) : relevés en recette UAT, non affectés aux lots 1 à 3.
- [ ] Sécurisation du pointage manuel (D-P21 à D-P26, § 14.2 octies, demande de l’utilisateur du 10/11/2026 « le plus sûr ») : valeurs à faire confirmer par le client — plafond 300 m (société, pas par site) ; refus d’office 422 sans circuit RH ; QR invalide / expiré / révoqué, emplacement absent, site inactif et position absente non rattrapables (aucun recours tant que la RH n’a pas corrigé le site : une saisie RH directe d’un pointage serait un nouveau besoin) ; délai de demande 2 h ; expiration 24 h sans calendrier ouvré ; six signaux de vigilance et commentaire obligatoire (RH compris) ; pas de carte ni de coordonnées ; une seule demande par refus même après refus du valideur ; demande expirée non comptée dans le seuil mensuel ; signaux cachés au demandeur ; site ancien sans mode QR traité comme PAPIER ; service qui refuse de démarrer si un réglage est hors plage (précisions D-P21.b à D-P24.e du 11/11/2026). Option client ouverte : interdire le pointage manuel ou réduire le plafond sur les sites PAPIER (D-P25).
- [ ] Architecte : choisir le modèle de comparaison faciale embarqué (ML Kit ne compare pas les visages ; ex. MobileFaceNet via TFLite) compatible Flutter 3.29.2, et un `device_id` stable.

- [ ] **Moteur de workflow et multi-société (besoin client du 17/11/2026, spec `docs/specs/SPEC-moteur-workflow.md` § 8)** : choix par défaut à faire trancher par le client — Q-SOC-01 à Q-SOC-08 (code société à la connexion, un compte = une société, rôle PLATEFORME de l’éditeur, référentiels propres à chaque société, une durée hebdomadaire par société, juriste : congés et heures sup selon le régime 40 h / 48 h, base de décompte des congés, identité visuelle) et Q-WF-01 à Q-WF-18 (qui conçoit les circuits, type sans circuit fermé, noms des valideurs cachés au demandeur, pas d’approbation automatique des congés, délais 2 jours ouvrés + relance + escalade RH, délégation automatique pendant un congé, séparation des tâches, renvois limités à 3, quatre yeux, vote « tous », processus d’arrivée / départ, conservation 5 ans, DG valideur sur mobile seulement).

---

## 24. Glossaire

| Terme | Définition |
|---|---|
| **SIRH** | Système d’information des ressources humaines |
| **RO** | Responsable opérationnel de l’unité |
| **RRH** | Responsable ressources humaines |
| **FIFO** | Premier arrivé, premier servi (file documents) |
| **SLA** | Délai maximal de traitement d’un document |
| **CDC** | Cahier des charges (vision v2) |
| **Campagne** | Période d’évaluation RH (semestrielle ou annuelle ; trimestrielle = cible) |
| **Template** | Questionnaire réutilisable (général / standard ou compétences / technique) |
| **Famille métier** | Catalogue RH pour matcher le template technique d’évaluation (ex. développement, génie civil) — distinct du `profil_acces` |
| **Niveau de séniorité** | Junior / Confirmé / Senior / Team lead — 2ᵉ axe du matching template technique |
| **Responsable** | Terme affiché à l’écran pour le valideur de 1er niveau (manager du nœud, D-H03) ; remplace « RO » dans l’interface (D-L01.e) |
| **Retard** | Minutes entre le début de l’horaire du jour du site (+ délai de grâce) et la première entrée retenue (D-P19) |
| **Numéro lisible** | Référence humaine d’une demande (`DEM-AAAAMM-NNNN`…), seule référence affichée (D-L02) |
| **Jour ouvré** | Lundi à vendredi, hors jour férié du paramétrage (D-S01, D-S02) ; unité du solde de congé |
| **Solde de congé** | Jours de congé annuel acquis (somme des mouvements), réservé (demandes en cours) et disponible (acquis − réservé) (D-S04) |
| **Mouvement de solde** | Variation immuable et tracée du solde : acquisition, congé pris, recrédit d’annulation, ajustement (D-S05) |
| **Paramètre système** | Valeur de paramétrage nécessaire au fonctionnement (cadenas) : modifiable en libellé, jamais supprimée (D-R02) |
| **GED** | Gestion électronique de documents |
| **ATS** | Applicant Tracking System (recrutement) |

---

*Document généré comme base fonctionnelle unique du dépôt. Toute évolution métier (nouveau type de demande, nouveau rôle, nouveau SLA) doit mettre à jour ce fichier en même temps que le code.*
