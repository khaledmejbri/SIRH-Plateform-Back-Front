import { useEffect, useRef, useState, type FormEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  envoyerFeedbackChatbot,
  getSuggestionsChatbot,
  listerConversationsChatbot,
  listerMessagesConversation,
  streamMessageChatbot,
  type ChatbotActionDto,
  type ChatbotConversationDto,
  type ChatbotMessageDto,
  type ChatbotSuggestionDto,
  type FeedbackChatbot,
} from '../api/engagement';
import { Icon } from './ui';

/** Vérifie qu'un deep-link est une route interne sûre de l'application web. */
export function estRouteWebInterne(route?: string | null): route is string {
  return typeof route === 'string' && route.startsWith('/app/');
}

export default function ChatbotWidget({
  ouvert: ouvertProp,
  onToggle,
}: {
  ouvert?: boolean;
  onToggle?: (ouvert: boolean) => void;
} = {}) {
  const navigate = useNavigate();
  const estControle = ouvertProp !== undefined;
  const [ouvertLocal, setOuvertLocal] = useState(false);
  const ouvert = estControle ? ouvertProp : ouvertLocal;
  const setOuvert = (val: boolean | ((prev: boolean) => boolean)) => {
    const next = typeof val === 'function' ? val(ouvert) : val;
    if (estControle) onToggle?.(next);
    else setOuvertLocal(next);
  };
  const [vueHistorique, setVueHistorique] = useState(false);

  const [suggestions, setSuggestions] = useState<ChatbotSuggestionDto[]>([]);
  const [conversations, setConversations] = useState<ChatbotConversationDto[]>([]);
  const [conversationId, setConversationId] = useState<string | null>(null);
  const [messages, setMessages] = useState<ChatbotMessageDto[]>([]);
  const [saisie, setSaisie] = useState('');
  const [streaming, setStreaming] = useState(false);
  const [erreur, setErreur] = useState<string | null>(null);

  const corpsRef = useRef<HTMLDivElement>(null);
  const abortRef = useRef<AbortController | null>(null);

  // Charge les suggestions à la première ouverture
  useEffect(() => {
    if (!ouvert || suggestions.length > 0) return;
    getSuggestionsChatbot('WEB')
      .then(setSuggestions)
      .catch(() => undefined);
  }, [ouvert, suggestions.length]);

  // Fermer avec Échap
  useEffect(() => {
    if (!ouvert) return undefined;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setOuvert(false);
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [ouvert]);

  // Défilement automatique vers le dernier message
  useEffect(() => {
    if (corpsRef.current && !vueHistorique) {
      corpsRef.current.scrollTop = corpsRef.current.scrollHeight;
    }
  }, [messages, vueHistorique, ouvert]);

  // Annulation d'un flux en cours au démontage
  useEffect(() => {
    return () => {
      abortRef.current?.abort();
    };
  }, []);

  async function chargerHistorique() {
    setVueHistorique(true);
    setErreur(null);
    try {
      const liste = await listerConversationsChatbot();
      setConversations(liste);
    } catch (e) {
      setErreur(e instanceof Error ? e.message : 'Impossible de charger l’historique.');
    }
  }

  async function ouvrirConversation(convId: string) {
    setErreur(null);
    try {
      const msgs = await listerMessagesConversation(convId);
      setConversationId(convId);
      setMessages(msgs);
      setVueHistorique(false);
    } catch (e) {
      setErreur(e instanceof Error ? e.message : 'Impossible de charger la conversation.');
    }
  }

  function nouvelleConversation() {
    abortRef.current?.abort();
    setStreaming(false);
    setConversationId(null);
    setMessages([]);
    setVueHistorique(false);
    setErreur(null);
  }

  async function envoyerQuestion(texteBrut: string) {
    const contenu = texteBrut.trim();
    if (!contenu || streaming) return;

    setVueHistorique(false);
    setErreur(null);
    setSaisie('');

    const tempUserId = `tmp-u-${Date.now()}`;
    const tempAssistantId = `tmp-a-${Date.now()}`;
    const maintenant = new Date().toISOString();

    setMessages((prev) => [
      ...prev,
      {
        id: tempUserId,
        conversationId: conversationId ?? '',
        role: 'UTILISATEUR',
        contenu,
        creeLe: maintenant,
      },
      {
        id: tempAssistantId,
        conversationId: conversationId ?? '',
        role: 'ASSISTANT',
        contenu: '',
        actions: [],
        creeLe: maintenant,
      },
    ]);

    const controller = new AbortController();
    abortRef.current = controller;
    setStreaming(true);

    let realAssistantId = tempAssistantId;

    try {
      await streamMessageChatbot(
        { conversationId, message: contenu, canal: 'WEB' },
        {
          onMeta: (meta) => {
            if (meta.conversationId) setConversationId(meta.conversationId);
            const assistantId = meta.messageId ?? meta.assistantMessageId;
            if (assistantId && assistantId !== realAssistantId) {
              const ancienId = realAssistantId;
              realAssistantId = assistantId;
              setMessages((prev) =>
                prev.map((m) =>
                  m.id === ancienId
                    ? { ...m, id: assistantId, conversationId: meta.conversationId || m.conversationId }
                    : m,
                ),
              );
            }
          },
          onDelta: (delta) => {
            const cibleId = realAssistantId;
            setMessages((prev) =>
              prev.map((m) =>
                m.id === cibleId ? { ...m, contenu: m.contenu + delta } : m,
              ),
            );
          },
          onActions: (actions) => {
            const cibleId = realAssistantId;
            setMessages((prev) =>
              prev.map((m) => (m.id === cibleId ? { ...m, actions } : m)),
            );
          },
          onDone: (done) => {
            if (done.conversationId) setConversationId(done.conversationId);
            const ancienId = realAssistantId;
            const idFinal = done.messageAssistant?.id ?? done.messageId ?? ancienId;
            const contenuFinal = done.messageAssistant?.contenu;
            const actionsFinales = done.messageAssistant?.actions;
            realAssistantId = idFinal;
            setMessages((prev) =>
              prev.map((m) =>
                m.id === ancienId
                  ? {
                      ...m,
                      id: idFinal,
                      contenu: m.contenu || contenuFinal || '',
                      actions: m.actions && m.actions.length > 0 ? m.actions : (actionsFinales ?? m.actions),
                    }
                  : m,
              ),
            );
          },
        },
        { signal: controller.signal },
      );
    } catch (e) {
      if (!controller.signal.aborted) {
        const msg = e instanceof Error ? e.message : 'Erreur de communication avec l’assistant.';
        setErreur(msg);
        setMessages((prev) =>
          prev.map((m) =>
            m.id === realAssistantId && !m.contenu
              ? { ...m, contenu: 'Désolé, une erreur est survenue lors de la réponse.' }
              : m,
          ),
        );
      }
    } finally {
      setStreaming(false);
    }
  }

  async function donnerFeedback(messageId: string, feedback: FeedbackChatbot) {
    if (messageId.startsWith('tmp-')) return;
    try {
      const maj = await envoyerFeedbackChatbot(messageId, feedback);
      setMessages((prev) =>
        prev.map((m) => (m.id === messageId ? { ...m, feedback: maj.feedback ?? feedback } : m)),
      );
    } catch {
      // Silencieux si échec réseau mineur
    }
  }

  function cliquerAction(action: ChatbotActionDto) {
    const cible = action.route ?? action.routeWeb;
    if (estRouteWebInterne(cible)) {
      navigate(cible);
    }
  }

  function onSubmit(e: FormEvent) {
    e.preventDefault();
    void envoyerQuestion(saisie);
  }

  return (
    <>
      {ouvert ? (
        <section className="chatbot-panel" role="dialog" aria-label="Assistant RH">
          <header className="chatbot-panel__head">
            <h2 className="chatbot-panel__title">Assistant RH</h2>
            <div style={{ display: 'flex', alignItems: 'center', gap: 4 }}>
              <button
                type="button"
                className="btn btn--ghost btn--sm"
                onClick={() => (vueHistorique ? setVueHistorique(false) : void chargerHistorique())}
              >
                {vueHistorique ? 'Discussion' : 'Historique'}
              </button>
              <button
                type="button"
                className="btn btn--ghost btn--sm"
                onClick={nouvelleConversation}
                title="Nouvelle conversation"
              >
                <Icon name="plus" size={14} />
              </button>
              <button
                type="button"
                className="btn btn--ghost btn--sm"
                aria-label="Fermer l’assistant RH"
                onClick={() => setOuvert(false)}
              >
                <Icon name="x" size={16} />
              </button>
            </div>
          </header>

          <div className="chatbot-panel__body" ref={corpsRef}>
            {erreur ? (
              <div className="alert alert--error" role="alert">
                {erreur}
              </div>
            ) : null}

            {vueHistorique ? (
              <div className="chatbot-history">
                {conversations.length === 0 ? (
                  <p className="note-card__meta">Aucune conversation enregistrée.</p>
                ) : (
                  conversations.map((c) => (
                    <button
                      key={c.id}
                      type="button"
                      className="chatbot-history__item"
                      onClick={() => void ouvrirConversation(c.id)}
                    >
                      <span>{c.titre || 'Conversation sans titre'}</span>
                      <Icon name="chevronRight" size={14} />
                    </button>
                  ))
                )}
              </div>
            ) : (
              <>
                {messages.length === 0 ? (
                  <div>
                    <p className="note-card__meta" style={{ marginTop: 0 }}>
                      Bonjour ! Posez une question ou choisissez une suggestion rapide :
                    </p>
                    <div className="chatbot-suggestions">
                      {suggestions.map((s) => (
                        <button
                          key={s.id ?? s.question}
                          type="button"
                          className="chatbot-suggestion-btn"
                          onClick={() => void envoyerQuestion(s.question)}
                        >
                          {s.titre}
                        </button>
                      ))}
                    </div>
                  </div>
                ) : null}

                {messages.map((m) => (
                  <div
                    key={m.id}
                    className={`chatbot-msg ${m.role === 'UTILISATEUR' ? 'chatbot-msg--user' : 'chatbot-msg--assistant'}`}
                  >
                    <div className="chatbot-msg__bubble">
                      {m.contenu || (streaming && m.role === 'ASSISTANT' ? 'Rédaction en cours…' : '')}
                    </div>

                    {m.role === 'ASSISTANT' && m.actions && m.actions.length > 0 ? (
                      <div className="chatbot-msg__actions">
                        {m.actions.map((a, idx) => {
                          const cible = a.route ?? a.routeWeb;
                          return estRouteWebInterne(cible) ? (
                            <button
                              key={a.id ?? `${m.id}-act-${idx}`}
                              type="button"
                              className="btn btn--secondary btn--sm"
                              onClick={() => cliquerAction(a)}
                            >
                              {a.libelle}
                            </button>
                          ) : null;
                        })}
                      </div>
                    ) : null}

                    {m.role === 'ASSISTANT' && !m.id.startsWith('tmp-') && m.contenu ? (
                      <div className="chatbot-msg__feedback">
                        <button
                          type="button"
                          className={`btn btn--ghost btn--sm${m.feedback === 'UTILE' ? ' btn--primary' : ''}`}
                          aria-pressed={m.feedback === 'UTILE'}
                          onClick={() => void donnerFeedback(m.id, 'UTILE')}
                        >
                          Utile
                        </button>
                        <button
                          type="button"
                          className={`btn btn--ghost btn--sm${m.feedback === 'INUTILE' ? ' btn--primary' : ''}`}
                          aria-pressed={m.feedback === 'INUTILE'}
                          onClick={() => void donnerFeedback(m.id, 'INUTILE')}
                        >
                          Inutile
                        </button>
                      </div>
                    ) : null}
                  </div>
                ))}
              </>
            )}
          </div>

          {!vueHistorique ? (
            <form className="chatbot-panel__footer" onSubmit={onSubmit}>
              <input
                type="text"
                className="field-input"
                placeholder="Posez votre question…"
                aria-label="Message pour l’assistant RH"
                value={saisie}
                onChange={(e) => setSaisie(e.target.value)}
                disabled={streaming}
              />
              <button
                type="submit"
                className="btn btn--primary btn--sm"
                disabled={streaming || !saisie.trim()}
                aria-label="Envoyer"
              >
                <Icon name="send" size={14} />
              </button>
            </form>
          ) : null}
        </section>
      ) : null}

      {!estControle ? (
        <button
          type="button"
          className="btn btn--primary btn--sm"
          aria-label={ouvert ? 'Fermer l’assistant RH' : 'Ouvrir l’assistant RH'}
          aria-expanded={ouvert}
          onClick={() => setOuvert((v) => !v)}
        >
          <Icon name="info" size={16} />
          <span>Assistant RH</span>
        </button>
      ) : null}
    </>
  );
}
