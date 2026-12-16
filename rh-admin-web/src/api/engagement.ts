import { apiFetch, clearToken, getToken } from './auth';

/* ─── Types Notes de service (M03) ─────────────────────────────────────────── */

export type CategorieNote = 'GENERALE' | 'RH' | 'SECURITE' | 'EVENEMENT' | 'DIRECTION';
export type StatutNote = 'BROUILLON' | 'PUBLIEE' | 'ARCHIVEE';

export interface NoteServiceDto {
  id: string;
  numero: string;
  titre: string;
  contenu: string;
  categorie: CategorieNote;
  statut: StatutNote;
  epinglee: boolean;
  accuseLectureRequis: boolean;
  imageUrl?: string | null;
  aImage?: boolean;
  auteurCompteId: string;
  auteurNom?: string | null;
  nbLikes: number;
  nbCommentaires: number;
  nbLectures?: number;
  aimeParMoi: boolean;
  luParMoi: boolean;
  publieeLe?: string | null;
  creeLe: string;
  modifieeLe?: string | null;
  auteurRole?: string | null;
}

export interface PageNotesDto {
  contenu: NoteServiceDto[];
  page: number;
  taille: number;
  totalElements: number;
  totalPages: number;
}

export interface NoteCommentaireDto {
  id: string;
  noteId: string;
  auteurCompteId: string;
  auteurNom?: string | null;
  contenu: string;
  creeLe: string;
}

export interface NoteLectureDto {
  id?: string;
  noteId?: string;
  compteId: string;
  nomComplet?: string | null;
  luLe: string;
}

export interface NoteAdminPayload {
  titre: string;
  contenu: string;
  categorie: CategorieNote;
  epinglee: boolean;
  accuseLectureRequis: boolean;
}

/* ─── Types Chatbot (M11) ──────────────────────────────────────────────────── */

export type FeedbackChatbot = 'UTILE' | 'INUTILE';

export interface ChatbotActionDto {
  id?: string;
  libelle: string;
  route?: string | null;
  routeWeb?: string | null;
  type?: string | null;
}

export interface ChatbotSuggestionDto {
  id?: string;
  titre: string;
  question: string;
  categorie?: string | null;
}

export interface ChatbotConversationDto {
  id: string;
  titre?: string | null;
  canal?: 'WEB' | 'MOBILE';
  creeLe: string;
  modifieeLe?: string | null;
}

export interface ChatbotMessageDto {
  id: string;
  conversationId: string;
  role: 'UTILISATEUR' | 'ASSISTANT';
  contenu: string;
  intention?: string | null;
  actions?: ChatbotActionDto[];
  feedback?: FeedbackChatbot | null;
  creeLe: string;
}

export interface ChatbotFaqDto {
  id: string;
  question: string;
  motsCles: string;
  reponse: string;
  categorie?: string | null;
  rolesAutorises?: string | null;
  lienWeb?: string | null;
  lienMobile?: string | null;
  actif: boolean;
  creeLe?: string;
  modifieeLe?: string | null;
}

export interface PageResponseDto<T> {
  contenu: T[];
  page: number;
  taille: number;
  totalElements: number;
  totalPages: number;
}

function extraireContenuPage<T>(data: T[] | PageResponseDto<T>): T[] {
  return Array.isArray(data) ? data : (data?.contenu ?? []);
}

/* ─── Erreurs & Utilitaires HTTP / Idempotence ─────────────────────────────── */

export class EngagementApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly code?: string,
  ) {
    super(message);
    this.name = 'EngagementApiError';
  }
}

/** Génère un UUID v4 pour l'en-tête `Idempotency-Key` (max 64 car.). */
export function genererCleIdempotence(): string {
  if (typeof globalThis.crypto?.randomUUID === 'function') {
    return globalThis.crypto.randomUUID();
  }
  const bytes = new Uint8Array(16);
  if (typeof globalThis.crypto?.getRandomValues === 'function') {
    globalThis.crypto.getRandomValues(bytes);
  } else {
    for (let i = 0; i < 16; i += 1) {
      bytes[i] = Math.floor(Math.random() * 256);
    }
  }
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

async function handleEngagementResponse<T>(res: Response): Promise<T> {
  if (res.status === 401) {
    clearToken();
    if (typeof window !== 'undefined') {
      window.location.href = '/login';
    }
    throw new EngagementApiError('Session expirée', 401);
  }
  const text = await res.text();
  if (!res.ok) {
    let body: { erreur?: string; message?: string; code?: string } = {};
    if (text) {
      try {
        body = JSON.parse(text) as { erreur?: string; message?: string; code?: string };
      } catch {
        body = {};
      }
    }
    throw new EngagementApiError(
      body.erreur ?? body.message ?? (res.statusText || `Erreur HTTP ${res.status}`),
      res.status,
      body.code,
    );
  }
  if (!text) return undefined as T;
  return JSON.parse(text) as T;
}

/* ─── API Notes de service (Utilisateur) ───────────────────────────────────── */

export function listerNotes(params: {
  page?: number;
  taille?: number;
  categorie?: string;
  q?: string;
  epingleeUniquement?: boolean;
} = {}): Promise<PageNotesDto> {
  const q = new URLSearchParams();
  if (params.page !== undefined) q.set('page', String(params.page));
  if (params.taille !== undefined) q.set('taille', String(params.taille));
  if (params.categorie) q.set('categorie', params.categorie);
  if (params.q && params.q.trim()) q.set('q', params.q.trim());
  if (params.epingleeUniquement) q.set('epingleeUniquement', 'true');
  const qs = q.toString();
  return apiFetch(`/api/rh/v1/notes${qs ? `?${qs}` : ''}`).then((r) => handleEngagementResponse<PageNotesDto>(r));
}

export function getNote(id: string): Promise<NoteServiceDto> {
  return apiFetch(`/api/rh/v1/notes/${encodeURIComponent(id)}`).then((r) => handleEngagementResponse<NoteServiceDto>(r));
}

export function likerNote(id: string): Promise<NoteServiceDto> {
  return apiFetch(`/api/rh/v1/notes/${encodeURIComponent(id)}/like`, {
    method: 'PUT',
  }).then((r) => handleEngagementResponse<NoteServiceDto>(r));
}

export function retirerLikeNote(id: string): Promise<NoteServiceDto> {
  return apiFetch(`/api/rh/v1/notes/${encodeURIComponent(id)}/like`, {
    method: 'DELETE',
  }).then((r) => handleEngagementResponse<NoteServiceDto>(r));
}

export function marquerNoteLue(id: string): Promise<NoteServiceDto> {
  return apiFetch(`/api/rh/v1/notes/${encodeURIComponent(id)}/lecture`, {
    method: 'PUT',
  }).then((r) => handleEngagementResponse<NoteServiceDto>(r));
}

export function listerCommentairesNote(id: string): Promise<NoteCommentaireDto[]> {
  return apiFetch(`/api/rh/v1/notes/${encodeURIComponent(id)}/commentaires`)
    .then((r) => handleEngagementResponse<NoteCommentaireDto[] | PageResponseDto<NoteCommentaireDto>>(r))
    .then(extraireContenuPage);
}

export function ajouterCommentaireNote(
  id: string,
  contenu: string,
  idempotencyKey: string = genererCleIdempotence(),
): Promise<NoteCommentaireDto> {
  return apiFetch(`/api/rh/v1/notes/${encodeURIComponent(id)}/commentaires`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Idempotency-Key': idempotencyKey,
    },
    body: JSON.stringify({ contenu }),
  }).then((r) => handleEngagementResponse<NoteCommentaireDto>(r));
}

export function supprimerCommentaireNote(noteId: string, commentId: string): Promise<void> {
  return apiFetch(
    `/api/rh/v1/notes/${encodeURIComponent(noteId)}/commentaires/${encodeURIComponent(commentId)}`,
    { method: 'DELETE' },
  ).then((r) => handleEngagementResponse<void>(r));
}

/** Charge l'image d'une note via `fetch` authentifié (Bearer) et retourne une URL Blob. */
export async function chargerImageNoteBlobUrl(id: string, signal?: AbortSignal): Promise<string | null> {
  const res = await apiFetch(`/api/rh/v1/notes/${encodeURIComponent(id)}/image`, {
    signal,
    headers: { Accept: 'image/*' },
  });
  if (res.status === 404) return null;
  if (!res.ok) throw new EngagementApiError('Impossible de charger l’image', res.status);
  const blob = await res.blob();
  return URL.createObjectURL(blob);
}

/* ─── API Notes de service (Administration RH / ADMIN / DIRECTION) ───────── */

export function listerNotesAdmin(params: {
  page?: number;
  taille?: number;
  statut?: string;
  categorie?: string;
  q?: string;
} = {}): Promise<PageNotesDto> {
  const q = new URLSearchParams();
  if (params.page !== undefined) q.set('page', String(params.page));
  if (params.taille !== undefined) q.set('taille', String(params.taille));
  if (params.statut) q.set('statut', params.statut);
  if (params.categorie) q.set('categorie', params.categorie);
  if (params.q && params.q.trim()) q.set('q', params.q.trim());
  const qs = q.toString();
  return apiFetch(`/api/rh/v1/admin/notes${qs ? `?${qs}` : ''}`).then((r) =>
    handleEngagementResponse<PageNotesDto>(r),
  );
}

export function creerNoteAdmin(
  payload: NoteAdminPayload,
  idempotencyKey: string = genererCleIdempotence(),
): Promise<NoteServiceDto> {
  return apiFetch('/api/rh/v1/admin/notes', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Idempotency-Key': idempotencyKey,
    },
    body: JSON.stringify(payload),
  }).then((r) => handleEngagementResponse<NoteServiceDto>(r));
}

export function modifierNoteAdmin(id: string, payload: NoteAdminPayload): Promise<NoteServiceDto> {
  return apiFetch(`/api/rh/v1/admin/notes/${encodeURIComponent(id)}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  }).then((r) => handleEngagementResponse<NoteServiceDto>(r));
}

export function publierNoteAdmin(
  id: string,
  idempotencyKey: string = genererCleIdempotence(),
): Promise<NoteServiceDto> {
  return apiFetch(`/api/rh/v1/admin/notes/${encodeURIComponent(id)}/publier`, {
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey },
  }).then((r) => handleEngagementResponse<NoteServiceDto>(r));
}

export function archiverNoteAdmin(
  id: string,
  idempotencyKey: string = genererCleIdempotence(),
): Promise<NoteServiceDto> {
  return apiFetch(`/api/rh/v1/admin/notes/${encodeURIComponent(id)}/archiver`, {
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey },
  }).then((r) => handleEngagementResponse<NoteServiceDto>(r));
}

export function uploadImageNoteAdmin(
  id: string,
  fichier: File,
  idempotencyKey: string = genererCleIdempotence(),
): Promise<NoteServiceDto> {
  const form = new FormData();
  form.append('fichier', fichier);
  return apiFetch(`/api/rh/v1/admin/notes/${encodeURIComponent(id)}/image`, {
    method: 'POST',
    headers: { 'Idempotency-Key': idempotencyKey },
    body: form,
  }).then((r) => handleEngagementResponse<NoteServiceDto>(r));
}

export function listerLecturesNoteAdmin(id: string): Promise<NoteLectureDto[]> {
  return apiFetch(`/api/rh/v1/admin/notes/${encodeURIComponent(id)}/lectures`)
    .then((r) => handleEngagementResponse<NoteLectureDto[] | PageResponseDto<NoteLectureDto>>(r))
    .then(extraireContenuPage);
}

/* ─── API Chatbot (M11) ───────────────────────────────────────────────────── */

export function getSuggestionsChatbot(canal: 'WEB' | 'MOBILE' = 'WEB'): Promise<ChatbotSuggestionDto[]> {
  return apiFetch(`/api/rh/v1/chatbot/suggestions?canal=${encodeURIComponent(canal)}`).then((r) =>
    handleEngagementResponse<ChatbotSuggestionDto[]>(r),
  );
}

export function listerConversationsChatbot(): Promise<ChatbotConversationDto[]> {
  return apiFetch('/api/rh/v1/chatbot/conversations')
    .then((r) =>
      handleEngagementResponse<ChatbotConversationDto[] | PageResponseDto<ChatbotConversationDto>>(r),
    )
    .then(extraireContenuPage);
}

export function listerMessagesConversation(id: string): Promise<ChatbotMessageDto[]> {
  return apiFetch(`/api/rh/v1/chatbot/conversations/${encodeURIComponent(id)}/messages`)
    .then((r) => handleEngagementResponse<ChatbotMessageDto[] | PageResponseDto<ChatbotMessageDto>>(r))
    .then(extraireContenuPage);
}

export function envoyerMessageChatbot(
  payload: { conversationId?: string | null; message: string; canal?: 'WEB' },
  idempotencyKey: string = genererCleIdempotence(),
): Promise<ChatbotMessageDto> {
  return apiFetch('/api/rh/v1/chatbot/messages', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Idempotency-Key': idempotencyKey,
    },
    body: JSON.stringify({ canal: 'WEB', ...payload }),
  }).then((r) => handleEngagementResponse<ChatbotMessageDto>(r));
}

export function envoyerFeedbackChatbot(
  messageId: string,
  feedback: FeedbackChatbot,
): Promise<ChatbotMessageDto> {
  return apiFetch(`/api/rh/v1/chatbot/messages/${encodeURIComponent(messageId)}/feedback`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ feedback }),
  }).then((r) => handleEngagementResponse<ChatbotMessageDto>(r));
}

export function listerFaqChatbotAdmin(): Promise<ChatbotFaqDto[]> {
  return apiFetch('/api/rh/v1/admin/chatbot/faq')
    .then((r) => handleEngagementResponse<ChatbotFaqDto[] | PageResponseDto<ChatbotFaqDto>>(r))
    .then(extraireContenuPage);
}

export function creerFaqChatbotAdmin(
  payload: Omit<ChatbotFaqDto, 'id'>,
  idempotencyKey: string = genererCleIdempotence(),
): Promise<ChatbotFaqDto> {
  return apiFetch('/api/rh/v1/admin/chatbot/faq', {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'Idempotency-Key': idempotencyKey,
    },
    body: JSON.stringify(payload),
  }).then((r) => handleEngagementResponse<ChatbotFaqDto>(r));
}

export function modifierFaqChatbotAdmin(
  id: string,
  payload: Omit<ChatbotFaqDto, 'id'>,
): Promise<ChatbotFaqDto> {
  return apiFetch(`/api/rh/v1/admin/chatbot/faq/${encodeURIComponent(id)}`, {
    method: 'PUT',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  }).then((r) => handleEngagementResponse<ChatbotFaqDto>(r));
}

export function supprimerFaqChatbotAdmin(id: string): Promise<void> {
  return apiFetch(`/api/rh/v1/admin/chatbot/faq/${encodeURIComponent(id)}`, {
    method: 'DELETE',
  }).then((r) => handleEngagementResponse<void>(r));
}

/* ─── Parseur & Clients SSE via fetch() streaming (Authorization: Bearer) ──── */

export interface SseFrame {
  event: string;
  data: string;
  id?: string;
}

/**
 * Parse un flux `ReadableStream<Uint8Array>` au format `text/event-stream`.
 * Ignore les commentaires/heartbeats (`: ping`) et gère les trames fragmentées.
 */
export async function lireFluxSse(
  body: ReadableStream<Uint8Array>,
  onFrame: (frame: SseFrame) => void,
  signal?: AbortSignal,
): Promise<void> {
  const reader = body.getReader();
  const decoder = new TextDecoder('utf-8');
  let buffer = '';
  let eventName = 'message';
  let dataLines: string[] = [];
  let eventId: string | undefined;

  const flush = () => {
    if (dataLines.length === 0) {
      eventName = 'message';
      eventId = undefined;
      return;
    }
    onFrame({
      event: eventName || 'message',
      data: dataLines.join('\n'),
      id: eventId,
    });
    eventName = 'message';
    dataLines = [];
    eventId = undefined;
  };

  try {
    while (true) {
      if (signal?.aborted) break;
      const { done, value } = await reader.read();
      if (done) break;
      buffer += decoder.decode(value, { stream: true });
      const lines = buffer.split(/\r?\n/);
      buffer = lines.pop() ?? '';

      for (const line of lines) {
        if (line === '') {
          flush();
          continue;
        }
        if (line.startsWith(':')) continue; // heartbeat (: ping)
        const colon = line.indexOf(':');
        const field = colon === -1 ? line : line.slice(0, colon);
        let val = colon === -1 ? '' : line.slice(colon + 1);
        if (val.startsWith(' ')) val = val.slice(1);

        if (field === 'event') eventName = val;
        else if (field === 'data') dataLines.push(val);
        else if (field === 'id') eventId = val;
      }
    }
    if (buffer.trim()) {
      const colon = buffer.indexOf(':');
      const field = colon === -1 ? buffer : buffer.slice(0, colon);
      let val = colon === -1 ? '' : buffer.slice(colon + 1);
      if (val.startsWith(' ')) val = val.slice(1);
      if (field === 'data') dataLines.push(val);
    }
    flush();
  } finally {
    reader.releaseLock();
  }
}

export interface SseEvenementNote {
  type: string;
  noteId?: string;
  note?: NoteServiceDto;
  commentaire?: NoteCommentaireDto;
  nbLikes?: number;
  nbCommentaires?: number;
  [cle: string]: unknown;
}

/**
 * Abonnement temps réel au fil des notes de service (`GET /api/rh/v1/notes/stream`).
 * Passe le JWT dans `Authorization: Bearer` (jamais dans l'URL) et reconnecte avec backoff.
 */
export function abonnerFluxNotes(callbacks: {
  onEvent: (evt: SseEvenementNote) => void;
  onConnect?: () => void;
  onError?: (err: unknown) => void;
}): () => void {
  const controller = new AbortController();
  let timer: number | undefined;
  let tentative = 0;

  const connecter = async () => {
    if (controller.signal.aborted) return;
    const token = getToken();
    if (!token) return;

    try {
      const res = await fetch('/api/rh/v1/notes/stream', {
        method: 'GET',
        headers: {
          Accept: 'text/event-stream',
          Authorization: `Bearer ${token}`,
        },
        signal: controller.signal,
      });

      if (res.status === 401 || res.status === 403) {
        callbacks.onError?.(new EngagementApiError('Non autorisé sur le flux SSE', res.status));
        return;
      }
      if (!res.ok || !res.body) {
        throw new EngagementApiError(`Flux SSE indisponible (${res.status})`, res.status);
      }

      tentative = 0;
      callbacks.onConnect?.();

      await lireFluxSse(
        res.body,
        (frame) => {
          if (!frame.data) return;
          try {
            const parsed = JSON.parse(frame.data) as {
              type?: string;
              donnees?: Record<string, unknown>;
              [cle: string]: unknown;
            };
            const payload =
              parsed.donnees && typeof parsed.donnees === 'object'
                ? parsed.donnees
                : parsed;
            callbacks.onEvent({
              ...payload,
              type: parsed.type ?? (payload.type as string | undefined) ?? frame.event,
            } as SseEvenementNote);
          } catch {
            // Ignore les trames non JSON
          }
        },
        controller.signal,
      );
    } catch (err) {
      if (controller.signal.aborted) return;
      callbacks.onError?.(err);
    }

    if (!controller.signal.aborted) {
      const delai = Math.min(30_000, 1000 * 2 ** tentative);
      tentative += 1;
      timer = window.setTimeout(() => {
        void connecter();
      }, delai);
    }
  };

  void connecter();

  return () => {
    controller.abort();
    if (timer !== undefined) window.clearTimeout(timer);
  };
}

export interface ChatbotStreamMeta {
  conversationId: string;
  messageId?: string;
  userMessageId?: string;
  assistantMessageId?: string;
}

export interface ChatbotStreamDone {
  conversationId: string;
  messageId?: string;
  messageAssistant?: {
    id?: string;
    contenu?: string;
    actions?: ChatbotActionDto[];
  };
}

/**
 * Envoie un message au chatbot en streaming SSE (`POST /api/rh/v1/chatbot/messages/stream`).
 * Gère les événements `meta`, `delta`, `actions`, `done`.
 */
export async function streamMessageChatbot(
  payload: { conversationId?: string | null; message: string; canal?: 'WEB' },
  callbacks: {
    onMeta?: (meta: ChatbotStreamMeta) => void;
    onDelta?: (texte: string) => void;
    onActions?: (actions: ChatbotActionDto[]) => void;
    onDone?: (done: ChatbotStreamDone) => void;
  },
  options: { idempotencyKey?: string; signal?: AbortSignal } = {},
): Promise<void> {
  const token = getToken();
  const headers: Record<string, string> = {
    'Content-Type': 'application/json',
    Accept: 'text/event-stream',
    'Idempotency-Key': options.idempotencyKey ?? genererCleIdempotence(),
  };
  if (token) headers.Authorization = `Bearer ${token}`;

  const res = await fetch('/api/rh/v1/chatbot/messages/stream', {
    method: 'POST',
    headers,
    body: JSON.stringify({ canal: 'WEB', ...payload }),
    signal: options.signal,
  });

  if (res.status === 401) {
    clearToken();
    if (typeof window !== 'undefined') window.location.href = '/login';
    throw new EngagementApiError('Session expirée', 401);
  }
  if (!res.ok || !res.body) {
    const errText = await res.text().catch(() => '');
    let msg = res.statusText || `Erreur HTTP ${res.status}`;
    try {
      const parsed = JSON.parse(errText) as { erreur?: string; message?: string };
      msg = parsed.erreur ?? parsed.message ?? msg;
    } catch {
      // keep default
    }
    throw new EngagementApiError(msg, res.status);
  }

  await lireFluxSse(
    res.body,
    (frame) => {
      if (!frame.data) return;
      if (frame.event === 'meta') {
        const meta = JSON.parse(frame.data) as ChatbotStreamMeta;
        callbacks.onMeta?.(meta);
      } else if (frame.event === 'delta') {
        try {
          const obj = JSON.parse(frame.data) as {
            texte?: string;
            text?: string;
            delta?: string;
            contenu?: string;
          } | string;
          const texte =
            typeof obj === 'string'
              ? obj
              : (obj.texte ?? obj.text ?? obj.delta ?? obj.contenu ?? '');
          if (texte) callbacks.onDelta?.(texte);
        } catch {
          callbacks.onDelta?.(frame.data);
        }
      } else if (frame.event === 'actions') {
        const parsed = JSON.parse(frame.data) as ChatbotActionDto[] | { actions: ChatbotActionDto[] };
        const liste = Array.isArray(parsed) ? parsed : (parsed.actions ?? []);
        callbacks.onActions?.(liste);
      } else if (frame.event === 'done') {
        const done = JSON.parse(frame.data) as ChatbotStreamDone;
        callbacks.onDone?.(done);
      }
    },
    options.signal,
  );
}
