import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  abonnerFluxNotes,
  ajouterCommentaireNote,
  creerNoteAdmin,
  genererCleIdempotence,
  likerNote,
  lireFluxSse,
  listerCommentairesNote,
  listerConversationsChatbot,
  listerLecturesNoteAdmin,
  listerMessagesConversation,
  marquerNoteLue,
  retirerLikeNote,
  streamMessageChatbot,
  uploadImageNoteAdmin,
  type SseFrame,
} from './engagement';

function creerSessionStorageMock(token = 'jwt-test-123') {
  const store = new Map<string, string>([['rh_admin_access_token', token]]);
  return {
    getItem: (k: string) => store.get(k) ?? null,
    setItem: (k: string, v: string) => {
      store.set(k, v);
    },
    removeItem: (k: string) => {
      store.delete(k);
    },
    clear: () => {
      store.clear();
    },
  };
}

function fluxDepuisChunks(chunks: string[]): ReadableStream<Uint8Array> {
  const encoder = new TextEncoder();
  return new ReadableStream<Uint8Array>({
    start(controller) {
      for (const c of chunks) {
        controller.enqueue(encoder.encode(c));
      }
      controller.close();
    },
  });
}

describe('engagement.ts — Idempotency-Key, REST & SSE streaming', () => {
  beforeEach(() => {
    vi.stubGlobal('sessionStorage', creerSessionStorageMock());
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('genererCleIdempotence génère un UUID v4 valide avec ou sans crypto.randomUUID', () => {
    const uuidRegex = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
    expect(genererCleIdempotence()).toMatch(uuidRegex);

    const originalCrypto = globalThis.crypto;
    vi.stubGlobal('crypto', {
      getRandomValues: originalCrypto.getRandomValues.bind(originalCrypto),
    });
    expect(genererCleIdempotence()).toMatch(uuidRegex);
  });

  it('envoie Idempotency-Key sur les mutations POST (création note et commentaire)', async () => {
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 201,
      text: async () => JSON.stringify({ id: 'n-1', titre: 'Note' }),
    });
    vi.stubGlobal('fetch', fetchMock);

    await creerNoteAdmin(
      { titre: 'Note', contenu: 'Contenu', categorie: 'RH', epinglee: false, accuseLectureRequis: false },
      'cle-fixe-1',
    );
    await ajouterCommentaireNote('n-1', 'Super !', 'cle-fixe-2');

    expect(fetchMock).toHaveBeenCalledTimes(2);
    const [url1, init1] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url1).toBe('/api/rh/v1/admin/notes');
    expect(init1.method).toBe('POST');
    expect(new Headers(init1.headers).get('Idempotency-Key')).toBe('cle-fixe-1');

    const [url2, init2] = fetchMock.mock.calls[1] as [string, RequestInit];
    expect(url2).toBe('/api/rh/v1/notes/n-1/commentaires');
    expect(init2.method).toBe('POST');
    expect(new Headers(init2.headers).get('Idempotency-Key')).toBe('cle-fixe-2');
  });

  it('utilise PUT/DELETE idempotents pour likes et accusés de lecture', async () => {
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      text: async () => JSON.stringify({ id: 'n-1', nbLikes: 1 }),
    });
    vi.stubGlobal('fetch', fetchMock);

    await likerNote('n-1');
    await retirerLikeNote('n-1');
    await marquerNoteLue('n-1');

    expect(fetchMock.mock.calls[0][0]).toBe('/api/rh/v1/notes/n-1/like');
    expect((fetchMock.mock.calls[0][1] as RequestInit).method).toBe('PUT');
    expect(fetchMock.mock.calls[1][0]).toBe('/api/rh/v1/notes/n-1/like');
    expect((fetchMock.mock.calls[1][1] as RequestInit).method).toBe('DELETE');
    expect(fetchMock.mock.calls[2][0]).toBe('/api/rh/v1/notes/n-1/lecture');
    expect((fetchMock.mock.calls[2][1] as RequestInit).method).toBe('PUT');
  });

  it('lireFluxSse parse des trames fragmentées et ignore les heartbeats', async () => {
    const stream = fluxDepuisChunks([
      ': ping\n\n',
      'event: meta\ndata: {"conversationId":"c1"}\n\n',
      'event: delta\ndata: {"text":"Bon',
      'jour"}\n\nevent: done\ndata: {"conversationId":"c1"}\n\n',
    ]);

    const frames: SseFrame[] = [];
    await lireFluxSse(stream, (f) => frames.push(f));

    expect(frames).toEqual([
      { event: 'meta', data: '{"conversationId":"c1"}', id: undefined },
      { event: 'delta', data: '{"text":"Bonjour"}', id: undefined },
      { event: 'done', data: '{"conversationId":"c1"}', id: undefined },
    ]);
  });

  it('uploadImageNoteAdmin envoie le champ multipart fichier avec Idempotency-Key', async () => {
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      text: async () => JSON.stringify({ id: 'n-1', aImage: true }),
    });
    vi.stubGlobal('fetch', fetchMock);

    const file = new File(['abc'], 'photo.png', { type: 'image/png' });
    await uploadImageNoteAdmin('n-1', file, 'img-key-1');

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/rh/v1/admin/notes/n-1/image');
    expect(init.method).toBe('POST');
    expect(new Headers(init.headers).get('Idempotency-Key')).toBe('img-key-1');
    const form = init.body as FormData;
    expect(form.get('fichier')).toBe(file);
    expect(form.get('file')).toBeNull();
  });

  it('déplie PageResponse.contenu sur les 4 endpoints paginés', async () => {
    const fetchMock = vi
      .fn()
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        text: async () => JSON.stringify({ contenu: [{ id: 'c1' }], totalElements: 1 }),
      })
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        text: async () => JSON.stringify({ contenu: [{ compteId: 'u1', nomComplet: 'Ali' }], totalElements: 1 }),
      })
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        text: async () => JSON.stringify({ contenu: [{ id: 'conv-1', creeLe: '2026-12-15T10:00:00Z' }], totalElements: 1 }),
      })
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        text: async () => JSON.stringify({ contenu: [{ id: 'm1', contenu: 'Bonjour' }], totalElements: 1 }),
      });
    vi.stubGlobal('fetch', fetchMock);

    expect(await listerCommentairesNote('n-1')).toEqual([{ id: 'c1' }]);
    expect(await listerLecturesNoteAdmin('n-1')).toEqual([{ compteId: 'u1', nomComplet: 'Ali' }]);
    expect(await listerConversationsChatbot()).toEqual([{ id: 'conv-1', creeLe: '2026-12-15T10:00:00Z' }]);
    expect(await listerMessagesConversation('conv-1')).toEqual([{ id: 'm1', contenu: 'Bonjour' }]);
  });

  it('streamMessageChatbot envoie { message } + Authorization Bearer et parse meta/delta.texte/actions/done', async () => {
    const stream = fluxDepuisChunks([
      'event: meta\ndata: {"conversationId":"conv-42","messageId":"msg-u1"}\n\n',
      'event: delta\ndata: {"texte":"Voici votre "}\n\n',
      'event: delta\ndata: {"texte":"solde."}\n\n',
      'event: actions\ndata: [{"libelle":"Voir soldes","route":"/app/conges/soldes"}]\n\n',
      'event: done\ndata: {"conversationId":"conv-42","messageAssistant":{"id":"msg-9"}}\n\n',
    ]);

    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: stream,
    });
    vi.stubGlobal('fetch', fetchMock);

    let fullText = '';
    let convId = '';
    let actionRoute = '';
    let doneId = '';

    await streamMessageChatbot(
      { message: 'Quel est mon solde ?' },
      {
        onMeta: (m) => {
          convId = m.conversationId;
        },
        onDelta: (t) => {
          fullText += t;
        },
        onActions: (a) => {
          actionRoute = a[0]?.route ?? '';
        },
        onDone: (d) => {
          doneId = d.messageAssistant?.id ?? d.messageId ?? '';
        },
      },
      { idempotencyKey: 'chat-key-1' },
    );

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/rh/v1/chatbot/messages/stream');
    expect(url).not.toContain('jwt-test-123');
    expect(JSON.parse(init.body as string)).toEqual({ canal: 'WEB', message: 'Quel est mon solde ?' });
    const headers = init.headers as Record<string, string>;
    expect(headers.Authorization).toBe('Bearer jwt-test-123');
    expect(headers['Idempotency-Key']).toBe('chat-key-1');

    expect(convId).toBe('conv-42');
    expect(fullText).toBe('Voici votre solde.');
    expect(actionRoute).toBe('/app/conges/soldes');
    expect(doneId).toBe('msg-9');
  });

  it('abonnerFluxNotes déplie l’enveloppe donnees et transmet les événements', async () => {
    const stream = fluxDepuisChunks([
      'event: message\ndata: {"type":"NOTE_LIKE_MAJ","societeId":"s1","donnees":{"noteId":"n-1","nbLikes":5}}\n\n',
    ]);
    const fetchMock = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      body: stream,
    });
    vi.stubGlobal('fetch', fetchMock);
    vi.stubGlobal('window', { setTimeout, clearTimeout });

    const recus: unknown[] = [];
    const unsubscribe = abonnerFluxNotes({
      onEvent: (evt) => recus.push(evt),
    });

    await new Promise((r) => setTimeout(r, 20));
    unsubscribe();

    const [url, init] = fetchMock.mock.calls[0] as [string, RequestInit];
    expect(url).toBe('/api/rh/v1/notes/stream');
    expect(url).not.toContain('jwt-test-123');
    expect((init.headers as Record<string, string>).Authorization).toBe('Bearer jwt-test-123');
    expect(recus).toEqual([{ type: 'NOTE_LIKE_MAJ', noteId: 'n-1', nbLikes: 5 }]);
  });
});
