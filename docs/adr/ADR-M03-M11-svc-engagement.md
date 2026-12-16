# ADR-M03-M11 — Microservice `svc-engagement` (Notes de service dynamiques & Chatbot guidé)

- **Statut** : Validé par l'utilisateur (15/12/2026)
- **Décideurs** : Utilisateur + Architecte Principal (Neon Max)
- **Modules couverts** : M03 (Notes de service / actualités) & M11 (Chatbot RH guidé)

## 1. Décisions d'architecture validées

1. **Topologie — 1 microservice modulaire `svc-engagement`** (port `8088`, base PostgreSQL `engagement_db`) :
   - 2 domaines métier strictement isolés : `com.hr.engagement.notes` (M03) et `com.hr.engagement.chatbot` (M11).
   - 2 préfixes gateway dédiés déclarés **avant** `/api/rh/v1/**` (`svc-referentiel-rh-v1`) dans `gateway/src/main/resources/application.yml` :
     `Path=/api/rh/v1/notes/**,/api/rh/v1/admin/notes/**,/api/rh/v1/chatbot/**,/api/rh/v1/admin/chatbot/**`
   - Justification : économise ~320 Mi RAM / 75m CPU sur la VM k3s 2 vCPU tout en permettant une extraction future sans casser les clients.

2. **Stack non bloquante & asynchrone — Spring Boot 4.0.3 MVC + Java 21 Virtual Threads + JPA (`sirh-commun`)** :
   - `spring.threads.virtual.enabled=true`, `spring.jpa.open-in-view=false`, Hikari `maximum-pool-size=10`.
   - Compatibilité 100 % avec `sirh-commun` (`SocieteFiltreJwt`, `SocieteFiltreInterne`, `@TenantId`, `SocieteContexte`).
   - Propagation obligatoire de `societeId` via `SocieteContexte.executer(societeId, ...)` dans toute tâche asynchrone (`CompletableFuture` / `@Async`), bornée par `Semaphore`.
   - Aucun appel HTTP aval ni streaming SSE dans une transaction JDBC ; effets secondaires Kafka/SSE en `@TransactionalEventListener(phase = AFTER_COMMIT)`.
   - `RestClient` sur `JdkClientHttpRequestFactory` (**jamais** `@LoadBalanced`). `ReentrantLock` au lieu de `synchronized`.

3. **Idempotence stricte** :
   - Likes & accusés de lecture : idempotence HTTP native `PUT` / `DELETE` (`/api/rh/v1/notes/{id}/like`, `/api/rh/v1/notes/{id}/lecture`) adossés à `UNIQUE(societe_id, note_id, compte_id)`.
   - Mutations `POST` (création note, commentaire, message chatbot) : en-tête `Idempotency-Key` (UUID v4, max 64 car.) persisté dans `eng_idempotency_record` (`UNIQUE(societe_id, compte_id, methode_chemin, cle_idempotence)`, hash `SHA-256`, TTL 24 h). Rejeu même hash → réponse identique + `X-Idempotency-Replayed: true` ; corps différent → `422 IDEMPOTENCY_KEY_REUSED_DIFFERENT_PAYLOAD` ; concurrence → `409 IDEMPOTENCY_IN_PROGRESS`.

4. **Temps réel — SSE dédié + Kafka** :
   - Topic Kafka `rh.engagement.evenements` → `SseHubService` filtré strictement par `societeId` (prêt multi-replica), heartbeat `: ping\n\n` toutes les 25 s, en-tête `X-Accel-Buffering: no`.
   - Notifications cloche persistées via Kafka `rh.notifications` (`NOTE_SERVICE_PUBLIEE`, `NOTE_SERVICE_COMMENTAIRE`), `notification_id` déterministe (`UUID.nameUUIDFromBytes`).
   - Auth SSE par en-tête `Authorization: Bearer` (web `fetch()` streaming, mobile `dio` `ResponseType.stream`), jamais de JWT dans l'URL.
   - Proxy Nginx (`proxy_buffering off`, `proxy_read_timeout 3600s`) et Caddy (`flush_interval -1`, pas de `encode gzip` sur `/stream`).

5. **Périmètre M03 Notes de service (v1)** :
   - Texte, titre, catégorie (`GENERALE`, `RH`, `SECURITE`, `EVENEMENT`, `DIRECTION`), épinglage, statut (`BROUILLON`, `PUBLIEE`, `ARCHIVEE`), numéro séquentiel `NDS-AAAAMM-NNNN`.
   - Image optionnelle stockée sur MinIO (bucket `sirh-notes`, taille max 5 Mo, MIME `image/jpeg|png|webp`).
   - Likes idempotents (`PUT`/`DELETE`), commentaires entre collaborateurs (suppression par l'auteur ou modération `RH`/`ADMIN`), accusé de lecture optionnel par note (`accuse_lecture_requis`).
   - **RBAC (décision A4)** : `RH` et `ADMIN` créent/modifient/publient/archivent/modèrent toutes les notes ; **`DIRECTION` est autorisée à créer/modifier/publier/archiver ses propres notes** (`auteur_compte_id == jwt_compte_id`, sinon `403`) et à lire/liker/commenter toutes les notes publiées. Tous les rôles authentifiés lisent, likent, commentent et accusent lecture des notes publiées de leur société.

6. **Moteur Chatbot M11 (Hybride)** :
   - **Couche 1 (défaut, < 150 ms, 0 €)** : moteur guidé déterministe (normalisation NFD + scoring mots-clés) + base de connaissances SIRH embarquée + FAQ société (`eng_chatbot_faq`) + actions/deep-links exacts filtrés par rôle JWT et canal (`WEB` / `MOBILE`).
   - **Couche 2 (données live lecture seule)** : appel parallèle VT (timeout 2 s, dégradation gracieuse) vers `svc-referentiel-rh` (`GET /internal/referentiel/v1/collaborateurs/par-compte/{compteId}/synthese-assistant`, protégé `X-Internal-Token` + `X-Societe-Id`). Identité résolue uniquement depuis le JWT.
   - **Couche 3 (LLM OpenAI-compatible gratuit / multi-clients)** : `ChatbotLlmAdapter` appelle tout endpoint standard `/v1/chat/completions` (non-streaming & streaming SSE sur Virtual Threads, borné par `Semaphore`, timeout 4 s) configuré par 4 variables (`ENGAGEMENT_CHATBOT_LLM_ENABLED`, `ENGAGEMENT_CHATBOT_LLM_BASE_URL`, `ENGAGEMENT_CHATBOT_LLM_MODEL`, `ENGAGEMENT_CHATBOT_LLM_API_KEY` optionnelle). Compatible **Groq** (`llama-3.1-8b-instant`), **Gemini** (endpoint OpenAI-compatible) pour 0 RAM / \$0 sur Azure Student Pack, et **Ollama** (`http://ollama:11434/v1`) pour les clients on-premise souverains. Aucune PII envoyée au LLM ; les deep-links restent validés côté serveur ; repli automatique transparent sur la couche 1 en cas d'erreur/timeout/clé absente.
   - Contrat SSE `POST /api/rh/v1/chatbot/messages/stream` : événements `meta`, `delta*`, `actions`, `done`.

## 2. Contrats d'API principaux

- **M03 Utilisateur** (`@PreAuthorize("isAuthenticated()")`) :
  - `GET /api/rh/v1/notes` (paginé, filtres `categorie`, `q`, `epingleeUniquement`)
  - `GET /api/rh/v1/notes/{id}`
  - `PUT /api/rh/v1/notes/{id}/like` · `DELETE /api/rh/v1/notes/{id}/like`
  - `PUT /api/rh/v1/notes/{id}/lecture`
  - `GET /api/rh/v1/notes/{id}/commentaires` · `POST /api/rh/v1/notes/{id}/commentaires`
  - `DELETE /api/rh/v1/notes/{id}/commentaires/{commentId}` (auteur ou `RH`/`ADMIN`)
  - `GET /api/rh/v1/notes/{id}/image` (flux image binaire depuis MinIO, vérifie `societeId`)
  - `GET /api/rh/v1/notes/stream` (`text/event-stream`)
- **M03 Administration** (`@PreAuthorize("hasAnyRole('RH','ADMIN','DIRECTION')")`) :
  - `GET /api/rh/v1/admin/notes` · `POST /api/rh/v1/admin/notes`
  - `PUT /api/rh/v1/admin/notes/{id}` · `POST /api/rh/v1/admin/notes/{id}/publier` · `POST /api/rh/v1/admin/notes/{id}/archiver`
  - `POST /api/rh/v1/admin/notes/{id}/image` (multipart)
  - `GET /api/rh/v1/admin/notes/{id}/lectures`
- **M11 Chatbot** (`@PreAuthorize("isAuthenticated()")`) :
  - `GET /api/rh/v1/chatbot/suggestions?canal=WEB|MOBILE`
  - `GET /api/rh/v1/chatbot/conversations` · `GET /api/rh/v1/chatbot/conversations/{id}/messages`
  - `POST /api/rh/v1/chatbot/messages` · `POST /api/rh/v1/chatbot/messages/stream` (`text/event-stream`)
  - `PUT /api/rh/v1/chatbot/messages/{id}/feedback` (`UTILE` | `INUTILE`)
  - CRUD `/api/rh/v1/admin/chatbot/faq` (`@PreAuthorize("hasAnyRole('RH','ADMIN')")`)
- **Interne (non routé gateway, `X-Internal-Token` + `X-Societe-Id`)** :
  - `svc-referentiel-rh` : `GET /internal/referentiel/v1/collaborateurs/par-compte/{compteId}/synthese-assistant`
  - `svc-identite-acces` : `GET /internal/identite/v1/comptes/actifs-ids`
