import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import { useSearchParams } from 'react-router-dom';
import { getToken } from '../api/auth';
import {
  abonnerFluxNotes,
  ajouterCommentaireNote,
  archiverNoteAdmin,
  chargerImageNoteBlobUrl,
  creerNoteAdmin,
  likerNote,
  listerCommentairesNote,
  listerLecturesNoteAdmin,
  listerNotes,
  listerNotesAdmin,
  marquerNoteLue,
  modifierNoteAdmin,
  publierNoteAdmin,
  retirerLikeNote,
  supprimerCommentaireNote,
  uploadImageNoteAdmin,
  type CategorieNote,
  type NoteAdminPayload,
  type NoteCommentaireDto,
  type NoteLectureDto,
  type NoteServiceDto,
  type StatutNote,
} from '../api/engagement';
import { canAccessBackoffice, canWriteBackoffice, currentUserId, isDirectionOnly } from '../auth/jwtRoles';
import { useConfirm } from '../components/ConfirmDialog';
import { EmptyState, ErrorAlert, Icon, LoadingState, PageHeader } from '../components/ui';
import { DialogPanel } from '../components/useDialogA11y';
import { formatDateHeure } from '../utils/format';

const CATEGORIES: { valeur: CategorieNote; libelle: string }[] = [
  { valeur: 'GENERALE', libelle: 'Générale' },
  { valeur: 'RH', libelle: 'Ressources Humaines' },
  { valeur: 'SECURITE', libelle: 'Sécurité' },
  { valeur: 'EVENEMENT', libelle: 'Événement' },
  { valeur: 'DIRECTION', libelle: 'Direction' },
];

const LIBELLE_CATEGORIE: Record<CategorieNote, string> = {
  GENERALE: 'Générale',
  RH: 'RH',
  SECURITE: 'Sécurité',
  EVENEMENT: 'Événement',
  DIRECTION: 'Direction',
};

const LIBELLE_STATUT: Record<StatutNote, { libelle: string; classe: string }> = {
  BROUILLON: { libelle: 'Brouillon', classe: 'status--neutral' },
  PUBLIEE: { libelle: 'Publiée', classe: 'status--success' },
  ARCHIVEE: { libelle: 'Archivée', classe: 'status--warning' },
};

const MAX_IMAGE_OCTETS = 5 * 1024 * 1024;
const TYPES_IMAGE_AUTORISES = new Set(['image/jpeg', 'image/png', 'image/webp']);

function lireUserId(): string | null {
  try {
    return currentUserId();
  } catch {
    return null;
  }
}

/**
 * RBAC décision A4 :
 * - RH et ADMIN gèrent toutes les notes.
 * - DIRECTION gère uniquement ses propres notes (`auteurCompteId === userId`).
 */
export function peutGererNote(
  note: Pick<NoteServiceDto, 'auteurCompteId'>,
  userId: string | null,
  token: string | null,
): boolean {
  if (canWriteBackoffice(token)) return true;
  if (isDirectionOnly(token)) {
    return userId !== null && note.auteurCompteId === userId;
  }
  return false;
}

/**
 * Suppression de commentaire : auteur du commentaire OU modération RH / ADMIN.
 */
export function peutSupprimerCommentaire(
  commentaire: Pick<NoteCommentaireDto, 'auteurCompteId'>,
  userId: string | null,
  token: string | null,
): boolean {
  if (canWriteBackoffice(token)) return true;
  return userId !== null && commentaire.auteurCompteId === userId;
}

function NoteImage({ noteId, titre }: { noteId: string; titre: string }) {
  const [url, setUrl] = useState<string | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    let blobUrl: string | null = null;
    chargerImageNoteBlobUrl(noteId, controller.signal)
      .then((resUrl) => {
        if (!controller.signal.aborted && resUrl) {
          blobUrl = resUrl;
          setUrl(resUrl);
        }
      })
      .catch(() => undefined);

    return () => {
      controller.abort();
      if (blobUrl) URL.revokeObjectURL(blobUrl);
    };
  }, [noteId]);

  if (!url) return null;
  return (
    <div className="note-card__image-wrap">
      <img className="note-card__image" src={url} alt={`Illustration : ${titre}`} />
    </div>
  );
}

export default function NotesServicePage() {
  const [searchParams] = useSearchParams();
  const noteIdCible = searchParams.get('noteId');
  const confirm = useConfirm();
  const token = getToken();
  const userId = useMemo(() => lireUserId(), []);
  const peutCreer = canAccessBackoffice(token);
  const estDirection = isDirectionOnly(token);

  const [onglet, setOnglet] = useState<'fil' | 'gestion'>('fil');
  const [recherche, setRecherche] = useState('');
  const [categorie, setCategorie] = useState('');
  const [epingleeUniquement, setEpingleeUniquement] = useState(false);
  const [statutAdmin, setStatutAdmin] = useState<'' | StatutNote>('');

  const [notes, setNotes] = useState<NoteServiceDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [err, setErr] = useState<string | null>(null);
  const [sseConnecte, setSseConnecte] = useState(false);

  // Commentaires ouverts par noteId
  const [commentairesOuverts, setCommentairesOuverts] = useState<Record<string, boolean>>({});
  const [commentairesParNote, setCommentairesParNote] = useState<Record<string, NoteCommentaireDto[]>>({});
  const [chargementCommentaires, setChargementCommentaires] = useState<Record<string, boolean>>({});
  const [brouillonCommentaire, setBrouillonCommentaire] = useState<Record<string, string>>({});
  const [envoiCommentaire, setEnvoiCommentaire] = useState<Record<string, boolean>>({});

  // Modale création / édition
  const [modalEdition, setModalEdition] = useState<{ ouverte: boolean; note: NoteServiceDto | null }>({
    ouverte: false,
    note: null,
  });
  const [formTitre, setFormTitre] = useState('');
  const [formContenu, setFormContenu] = useState('');
  const [formCategorie, setFormCategorie] = useState<CategorieNote>('GENERALE');
  const [formEpinglee, setFormEpinglee] = useState(false);
  const [formAccuseRequis, setFormAccuseRequis] = useState(false);
  const [formImage, setFormImage] = useState<File | null>(null);
  const [formErr, setFormErr] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);

  // Modale suivi des accusés de lecture
  const [modalLectures, setModalLectures] = useState<{
    note: NoteServiceDto | null;
    lectures: NoteLectureDto[];
    loading: boolean;
    erreur: string | null;
  }>({ note: null, lectures: [], loading: false, erreur: null });

  const chargerNotes = useCallback(async () => {
    setLoading(true);
    setErr(null);
    try {
      const page =
        onglet === 'fil'
          ? await listerNotes({
              taille: 50,
              categorie: categorie || undefined,
              q: recherche || undefined,
              epingleeUniquement,
            })
          : await listerNotesAdmin({
              taille: 50,
              statut: statutAdmin || undefined,
              categorie: categorie || undefined,
              q: recherche || undefined,
            });
      setNotes(page.contenu ?? []);
    } catch (e) {
      setErr(e instanceof Error ? e.message : 'Impossible de charger les notes de service.');
    } finally {
      setLoading(false);
    }
  }, [onglet, categorie, recherche, epingleeUniquement, statutAdmin]);

  useEffect(() => {
    void chargerNotes();
  }, [chargerNotes]);

  // Flux SSE temps réel sur le fil
  useEffect(() => {
    const unsubscribe = abonnerFluxNotes({
      onConnect: () => setSseConnecte(true),
      onError: () => setSseConnecte(false),
      onEvent: (evt) => {
        if (evt.type === 'NOTE_ARCHIVEE' && evt.noteId && onglet === 'fil') {
          setNotes((prev) => prev.filter((n) => n.id !== evt.noteId));
          return;
        }
        if (evt.note && onglet === 'fil') {
          setNotes((prev) => {
            if (evt.type === 'NOTE_ARCHIVEE') {
              return prev.filter((n) => n.id !== evt.note!.id);
            }
            const idx = prev.findIndex((n) => n.id === evt.note!.id);
            if (idx === -1) return [evt.note!, ...prev];
            const next = [...prev];
            next[idx] = { ...next[idx], ...evt.note! };
            return next;
          });
          return;
        }
        if (evt.noteId && (evt.nbLikes !== undefined || evt.nbCommentaires !== undefined)) {
          setNotes((prev) =>
            prev.map((n) =>
              n.id === evt.noteId
                ? {
                    ...n,
                    nbLikes: evt.nbLikes ?? n.nbLikes,
                    nbCommentaires: evt.nbCommentaires ?? n.nbCommentaires,
                  }
                : n,
            ),
          );
        }
        if (evt.noteId && evt.commentaire) {
          setCommentairesParNote((prev) => {
            const existants = prev[evt.noteId!];
            if (!existants) return prev;
            if (existants.some((c) => c.id === evt.commentaire!.id)) return prev;
            return { ...prev, [evt.noteId!]: [...existants, evt.commentaire!] };
          });
        }
        if (evt.type === 'NOTE_PUBLIEE' && !evt.note) {
          void chargerNotes();
        }
      },
    });
    return () => {
      setSseConnecte(false);
      unsubscribe();
    };
  }, [onglet, chargerNotes]);

  async function basculerLike(note: NoteServiceDto) {
    try {
      const maj = note.aimeParMoi ? await retirerLikeNote(note.id) : await likerNote(note.id);
      setNotes((prev) => prev.map((n) => (n.id === note.id ? { ...n, ...maj } : n)));
    } catch (e) {
      setErr(e instanceof Error ? e.message : 'Erreur lors de la mise à jour du like.');
    }
  }

  async function accuserLecture(note: NoteServiceDto) {
    try {
      const maj = await marquerNoteLue(note.id);
      setNotes((prev) => prev.map((n) => (n.id === note.id ? { ...n, ...maj, luParMoi: true } : n)));
    } catch (e) {
      setErr(e instanceof Error ? e.message : 'Erreur lors de l’enregistrement de l’accusé de lecture.');
    }
  }

  async function basculerCommentaires(noteId: string) {
    const ouvert = !commentairesOuverts[noteId];
    setCommentairesOuverts((prev) => ({ ...prev, [noteId]: ouvert }));
    if (ouvert && !commentairesParNote[noteId]) {
      setChargementCommentaires((prev) => ({ ...prev, [noteId]: true }));
      try {
        const liste = await listerCommentairesNote(noteId);
        setCommentairesParNote((prev) => ({ ...prev, [noteId]: liste }));
      } catch (e) {
        setErr(e instanceof Error ? e.message : 'Impossible de charger les commentaires.');
      } finally {
        setChargementCommentaires((prev) => ({ ...prev, [noteId]: false }));
      }
    }
  }

  async function envoyerCommentaire(e: FormEvent, noteId: string) {
    e.preventDefault();
    const texte = (brouillonCommentaire[noteId] ?? '').trim();
    if (!texte) return;
    setEnvoiCommentaire((prev) => ({ ...prev, [noteId]: true }));
    try {
      const nouveau = await ajouterCommentaireNote(noteId, texte);
      setBrouillonCommentaire((prev) => ({ ...prev, [noteId]: '' }));
      setCommentairesParNote((prev) => ({
        ...prev,
        [noteId]: [...(prev[noteId] ?? []), nouveau],
      }));
      setNotes((prev) =>
        prev.map((n) => (n.id === noteId ? { ...n, nbCommentaires: n.nbCommentaires + 1 } : n)),
      );
    } catch (errCom) {
      setErr(errCom instanceof Error ? errCom.message : 'Impossible d’ajouter le commentaire.');
    } finally {
      setEnvoiCommentaire((prev) => ({ ...prev, [noteId]: false }));
    }
  }

  async function supprimerCommentaire(noteId: string, comment: NoteCommentaireDto) {
    const ok = await confirm({
      title: 'Supprimer le commentaire ?',
      message: 'Cette action supprimera définitivement ce commentaire du fil.',
      confirmLabel: 'Supprimer',
      danger: true,
      envoyer: async () => {
        await supprimerCommentaireNote(noteId, comment.id);
        setCommentairesParNote((prev) => ({
          ...prev,
          [noteId]: (prev[noteId] ?? []).filter((c) => c.id !== comment.id),
        }));
        setNotes((prev) =>
          prev.map((n) =>
            n.id === noteId ? { ...n, nbCommentaires: Math.max(0, n.nbCommentaires - 1) } : n,
          ),
        );
      },
    });
    if (!ok) return;
  }

  function ouvrirCreation() {
    setFormTitre('');
    setFormContenu('');
    setFormCategorie('GENERALE');
    setFormEpinglee(false);
    setFormAccuseRequis(false);
    setFormImage(null);
    setFormErr(null);
    setModalEdition({ ouverte: true, note: null });
  }

  function ouvrirModification(note: NoteServiceDto) {
    setFormTitre(note.titre);
    setFormContenu(note.contenu);
    setFormCategorie(note.categorie);
    setFormEpinglee(note.epinglee);
    setFormAccuseRequis(note.accuseLectureRequis);
    setFormImage(null);
    setFormErr(null);
    setModalEdition({ ouverte: true, note });
  }

  async function enregistrerNote(e: FormEvent) {
    e.preventDefault();
    if (!formTitre.trim() || !formContenu.trim()) {
      setFormErr('Le titre et le contenu sont obligatoires.');
      return;
    }
    if (formImage) {
      if (!TYPES_IMAGE_AUTORISES.has(formImage.type)) {
        setFormErr('Format d’image non supporté (JPEG, PNG ou WebP uniquement).');
        return;
      }
      if (formImage.size > MAX_IMAGE_OCTETS) {
        setFormErr('L’image ne doit pas dépasser 5 Mo.');
        return;
      }
    }

    const payload: NoteAdminPayload = {
      titre: formTitre.trim(),
      contenu: formContenu.trim(),
      categorie: formCategorie,
      epinglee: formEpinglee,
      accuseLectureRequis: formAccuseRequis,
    };

    setSaving(true);
    setFormErr(null);
    try {
      let noteEnregistree = modalEdition.note
        ? await modifierNoteAdmin(modalEdition.note.id, payload)
        : await creerNoteAdmin(payload);

      if (formImage) {
        noteEnregistree = await uploadImageNoteAdmin(noteEnregistree.id, formImage);
      }

      setModalEdition({ ouverte: false, note: null });
      setNotes((prev) => {
        const idx = prev.findIndex((n) => n.id === noteEnregistree.id);
        if (idx === -1) return [noteEnregistree, ...prev];
        const next = [...prev];
        next[idx] = noteEnregistree;
        return next;
      });
      await chargerNotes();
    } catch (errSave) {
      setFormErr(errSave instanceof Error ? errSave.message : 'Erreur lors de l’enregistrement.');
    } finally {
      setSaving(false);
    }
  }

  async function publierNote(note: NoteServiceDto) {
    await confirm({
      title: 'Publier la note de service ?',
      message: `La note « ${note.titre} » sera visible par tous les collaborateurs et déclenchera une notification.`,
      confirmLabel: 'Publier',
      envoyer: async () => {
        const maj = await publierNoteAdmin(note.id);
        setNotes((prev) => prev.map((n) => (n.id === note.id ? maj : n)));
        await chargerNotes();
      },
    });
  }

  async function archiverNote(note: NoteServiceDto) {
    await confirm({
      title: 'Archiver la note de service ?',
      message: `La note « ${note.titre} » ne sera plus visible dans le fil publié.`,
      confirmLabel: 'Archiver',
      danger: true,
      envoyer: async () => {
        const maj = await archiverNoteAdmin(note.id);
        setNotes((prev) => prev.map((n) => (n.id === note.id ? maj : n)));
        await chargerNotes();
      },
    });
  }

  async function ouvrirLectures(note: NoteServiceDto) {
    setModalLectures({ note, lectures: [], loading: true, erreur: null });
    try {
      const lectures = await listerLecturesNoteAdmin(note.id);
      setModalLectures({ note, lectures, loading: false, erreur: null });
    } catch (e) {
      setModalLectures({
        note,
        lectures: [],
        loading: false,
        erreur: e instanceof Error ? e.message : 'Impossible de charger les accusés de lecture.',
      });
    }
  }

  return (
    <div className="page">
      <PageHeader
        title="Notes de service"
        lead="Communications internes, actualités RH et accusés de lecture"
        actions={
          <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
            <span className="sse-pill" title="Flux temps réel SSE">
              <span className={`sse-pill__dot${sseConnecte ? ' sse-pill__dot--live' : ''}`} />
              {sseConnecte ? 'Temps réel actif' : 'Connexion…'}
            </span>
            {peutCreer ? (
              <button type="button" className="btn btn--primary" onClick={ouvrirCreation}>
                <Icon name="plus" size={16} /> Nouvelle note
              </button>
            ) : null}
          </div>
        }
      />

      {peutCreer ? (
        <div className="tabs" role="tablist" aria-label="Vues des notes de service" style={{ marginBottom: 16 }}>
          <button
            type="button"
            role="tab"
            aria-selected={onglet === 'fil'}
            className={`tab${onglet === 'fil' ? ' tab--active' : ''}`}
            onClick={() => setOnglet('fil')}
          >
            Fil publié
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={onglet === 'gestion'}
            className={`tab${onglet === 'gestion' ? ' tab--active' : ''}`}
            onClick={() => setOnglet('gestion')}
          >
            {estDirection ? 'Mes notes & brouillons' : 'Gestion & brouillons'}
          </button>
        </div>
      ) : null}

      <div className="card" style={{ marginBottom: 16 }}>
        <div className="filters-bar" style={{ display: 'flex', flexWrap: 'wrap', gap: 12, alignItems: 'center' }}>
          <input
            type="search"
            className="input"
            placeholder="Rechercher par titre, numéro ou contenu…"
            aria-label="Rechercher une note de service"
            value={recherche}
            onChange={(e) => setRecherche(e.target.value)}
            style={{ minWidth: 240, flex: '1 1 240px' }}
          />
          <select
            className="input"
            aria-label="Filtrer par catégorie"
            value={categorie}
            onChange={(e) => setCategorie(e.target.value)}
          >
            <option value="">Toutes les catégories</option>
            {CATEGORIES.map((c) => (
              <option key={c.valeur} value={c.valeur}>
                {c.libelle}
              </option>
            ))}
          </select>

          {onglet === 'fil' ? (
            <label style={{ display: 'inline-flex', alignItems: 'center', gap: 6, fontSize: '0.9rem' }}>
              <input
                type="checkbox"
                checked={epingleeUniquement}
                onChange={(e) => setEpingleeUniquement(e.target.checked)}
              />
              Épinglées uniquement
            </label>
          ) : (
            <select
              className="input"
              aria-label="Filtrer par statut"
              value={statutAdmin}
              onChange={(e) => setStatutAdmin(e.target.value as '' | StatutNote)}
            >
              <option value="">Tous les statuts</option>
              <option value="BROUILLON">Brouillon</option>
              <option value="PUBLIEE">Publiée</option>
              <option value="ARCHIVEE">Archivée</option>
            </select>
          )}
        </div>
      </div>

      {err ? (
        <ErrorAlert>
          {err}{' '}
          <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerNotes()}>
            Réessayer
          </button>
        </ErrorAlert>
      ) : null}

      {loading ? (
        <LoadingState />
      ) : notes.length === 0 ? (
        <EmptyState icon="file" title="Aucune note de service">
          {onglet === 'fil'
            ? 'Aucune note publiée ne correspond à vos critères.'
            : 'Aucune note trouvée dans cet espace de gestion.'}
        </EmptyState>
      ) : (
        <div className="notes-feed">
          {notes.map((note) => {
            const peutGerer = peutGererNote(note, userId, token);
            const commentaires = commentairesParNote[note.id] ?? [];
            const estOuvert = !!commentairesOuverts[note.id];
            const estCible = noteIdCible === note.id;
            const statutMeta = LIBELLE_STATUT[note.statut];

            return (
              <article
                key={note.id}
                className={`note-card${note.epinglee ? ' note-card--epinglee' : ''}`}
                style={estCible ? { outline: '2px solid var(--color-primary)' } : undefined}
              >
                <div className="note-card__header">
                  <div>
                    <div className="note-card__badges">
                      <span className="chip chip--neutral">{note.numero}</span>
                      <span className="chip chip--info">{LIBELLE_CATEGORIE[note.categorie] ?? note.categorie}</span>
                      {note.epinglee ? <span className="chip chip--warning">Épinglée</span> : null}
                      {onglet === 'gestion' && statutMeta ? (
                        <span className={`status ${statutMeta.classe}`}>{statutMeta.libelle}</span>
                      ) : null}
                      {note.accuseLectureRequis ? (
                        <span className="chip chip--neutral">Accusé de lecture requis</span>
                      ) : null}
                    </div>
                    <h2 className="note-card__title" style={{ marginTop: 8 }}>
                      {note.titre}
                    </h2>
                    <div className="note-card__meta">
                      Par {note.auteurNom || 'Direction / RH'} ·{' '}
                      {formatDateHeure(note.publieeLe ?? note.creeLe)}
                    </div>
                  </div>

                  {peutGerer ? (
                    <div className="note-card__admin-actions">
                      <button
                        type="button"
                        className="btn btn--secondary btn--sm"
                        onClick={() => ouvrirModification(note)}
                      >
                        <Icon name="edit" size={14} /> Modifier
                      </button>
                      {note.statut === 'BROUILLON' ? (
                        <button
                          type="button"
                          className="btn btn--primary btn--sm"
                          onClick={() => void publierNote(note)}
                        >
                          Publier
                        </button>
                      ) : null}
                      {note.statut === 'PUBLIEE' ? (
                        <button
                          type="button"
                          className="btn btn--secondary btn--sm"
                          onClick={() => void archiverNote(note)}
                        >
                          Archiver
                        </button>
                      ) : null}
                      {note.accuseLectureRequis ? (
                        <button
                          type="button"
                          className="btn btn--ghost btn--sm"
                          onClick={() => void ouvrirLectures(note)}
                        >
                          <Icon name="eye" size={14} /> Lectures ({note.nbLectures ?? 0})
                        </button>
                      ) : null}
                    </div>
                  ) : null}
                </div>

                {note.aImage || note.imageUrl ? <NoteImage noteId={note.id} titre={note.titre} /> : null}

                <p className="note-card__body">{note.contenu}</p>

                {note.statut === 'PUBLIEE' ? (
                  <div className="note-card__actions">
                    <div className="note-card__reactions">
                      <button
                        type="button"
                        className={`btn btn--sm ${note.aimeParMoi ? 'btn--primary' : 'btn--secondary'}`}
                        aria-pressed={note.aimeParMoi}
                        onClick={() => void basculerLike(note)}
                      >
                        J’aime ({note.nbLikes})
                      </button>
                      <button
                        type="button"
                        className="btn btn--secondary btn--sm"
                        aria-expanded={estOuvert}
                        onClick={() => void basculerCommentaires(note.id)}
                      >
                        Commentaires ({note.nbCommentaires})
                      </button>
                    </div>

                    {note.accuseLectureRequis ? (
                      note.luParMoi ? (
                        <span className="status status--success">
                          <Icon name="check" size={12} /> Lu
                        </span>
                      ) : (
                        <button
                          type="button"
                          className="btn btn--primary btn--sm"
                          onClick={() => void accuserLecture(note)}
                        >
                          <Icon name="check" size={14} /> J’ai lu
                        </button>
                      )
                    ) : null}
                  </div>
                ) : null}

                {estOuvert ? (
                  <div className="note-comments">
                    {chargementCommentaires[note.id] ? (
                      <p className="note-card__meta">Chargement des commentaires…</p>
                    ) : commentaires.length === 0 ? (
                      <p className="note-card__meta">Aucun commentaire pour le moment.</p>
                    ) : (
                      commentaires.map((c) => (
                        <div key={c.id} className="note-comment">
                          <div>
                            <div className="note-comment__meta">
                              <strong>{c.auteurNom || 'Collaborateur'}</strong> · {formatDateHeure(c.creeLe)}
                            </div>
                            <p className="note-comment__text">{c.contenu}</p>
                          </div>
                          {peutSupprimerCommentaire(c, userId, token) ? (
                            <button
                              type="button"
                              className="btn btn--ghost btn--sm"
                              aria-label="Supprimer le commentaire"
                              onClick={() => void supprimerCommentaire(note.id, c)}
                            >
                              <Icon name="trash" size={14} />
                            </button>
                          ) : null}
                        </div>
                      ))
                    )}

                    <form className="note-comment__form" onSubmit={(e) => void envoyerCommentaire(e, note.id)}>
                      <textarea
                        className="input"
                        rows={2}
                        placeholder="Ajouter un commentaire…"
                        aria-label="Ajouter un commentaire"
                        value={brouillonCommentaire[note.id] ?? ''}
                        onChange={(e) =>
                          setBrouillonCommentaire((prev) => ({ ...prev, [note.id]: e.target.value }))
                        }
                        disabled={!!envoiCommentaire[note.id]}
                      />
                      <button
                        type="submit"
                        className="btn btn--primary btn--sm"
                        disabled={!!envoiCommentaire[note.id] || !(brouillonCommentaire[note.id] ?? '').trim()}
                      >
                        <Icon name="send" size={14} /> Publier
                      </button>
                    </form>
                  </div>
                ) : null}
              </article>
            );
          })}
        </div>
      )}

      {/* Modale Création / Édition */}
      {modalEdition.ouverte ? (
        <DialogPanel
          label={modalEdition.note ? 'Modifier la note de service' : 'Nouvelle note de service'}
          onClose={() => !saving && setModalEdition({ ouverte: false, note: null })}
        >
          <h2 id="note-modal-title" className="modal__title">
            {modalEdition.note ? 'Modifier la note de service' : 'Nouvelle note de service'}
          </h2>
          <form onSubmit={(e) => void enregistrerNote(e)} className="modal__body">
            {formErr ? <div className="alert alert--error" role="alert">{formErr}</div> : null}

            <div className="field">
              <label htmlFor="note-titre" className="field-label">Titre *</label>
              <input
                id="note-titre"
                type="text"
                className="input"
                maxLength={200}
                value={formTitre}
                onChange={(e) => setFormTitre(e.target.value)}
                required
              />
            </div>

            <div className="field">
              <label htmlFor="note-categorie" className="field-label">Catégorie</label>
              <select
                id="note-categorie"
                className="input"
                value={formCategorie}
                onChange={(e) => setFormCategorie(e.target.value as CategorieNote)}
              >
                {CATEGORIES.map((c) => (
                  <option key={c.valeur} value={c.valeur}>
                    {c.libelle}
                  </option>
                ))}
              </select>
            </div>

            <div className="field">
              <label htmlFor="note-contenu" className="field-label">Contenu *</label>
              <textarea
                id="note-contenu"
                className="input"
                rows={6}
                value={formContenu}
                onChange={(e) => setFormContenu(e.target.value)}
                required
              />
            </div>

            <div className="field">
              <label htmlFor="note-image" className="field-label">
                Image optionnelle (JPEG, PNG ou WebP, max 5 Mo)
              </label>
              <input
                id="note-image"
                type="file"
                accept="image/jpeg,image/png,image/webp"
                onChange={(e) => setFormImage(e.target.files?.[0] ?? null)}
              />
            </div>

            <div style={{ display: 'flex', flexDirection: 'column', gap: 8, marginTop: 8 }}>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: 8 }}>
                <input
                  type="checkbox"
                  checked={formEpinglee}
                  onChange={(e) => setFormEpinglee(e.target.checked)}
                />
                Épingler en haut du fil
              </label>
              <label style={{ display: 'inline-flex', alignItems: 'center', gap: 8 }}>
                <input
                  type="checkbox"
                  checked={formAccuseRequis}
                  onChange={(e) => setFormAccuseRequis(e.target.checked)}
                />
                Accusé de lecture requis
              </label>
            </div>

            <div className="modal__actions">
              <button
                type="button"
                className="btn btn--secondary"
                disabled={saving}
                onClick={() => setModalEdition({ ouverte: false, note: null })}
              >
                Annuler
              </button>
              <button type="submit" className="btn btn--primary" disabled={saving}>
                {saving ? 'Enregistrement…' : 'Enregistrer'}
              </button>
            </div>
          </form>
        </DialogPanel>
      ) : null}

      {/* Modale Suivi des accusés de lecture */}
      {modalLectures.note ? (
        <DialogPanel
          label={`Suivi des accusés de lecture — ${modalLectures.note.numero}`}
          onClose={() => setModalLectures({ note: null, lectures: [], loading: false, erreur: null })}
        >
          <h2 id="lectures-modal-title" className="modal__title">
            Suivi des accusés de lecture — {modalLectures.note.numero}
          </h2>
          <div className="modal__body">
            {modalLectures.loading ? (
              <LoadingState />
            ) : modalLectures.erreur ? (
              <ErrorAlert>{modalLectures.erreur}</ErrorAlert>
            ) : modalLectures.lectures.length === 0 ? (
              <p className="note-card__meta">Aucun accusé de lecture enregistré pour le moment.</p>
            ) : (
              <table className="table">
                <thead>
                  <tr>
                    <th>Collaborateur</th>
                    <th>Lu le</th>
                  </tr>
                </thead>
                <tbody>
                  {modalLectures.lectures.map((l) => (
                    <tr key={l.compteId}>
                      <td>{l.nomComplet || 'Collaborateur'}</td>
                      <td>{formatDateHeure(l.luLe)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
            <div className="modal__actions">
              <button
                type="button"
                className="btn btn--secondary"
                onClick={() => setModalLectures({ note: null, lectures: [], loading: false, erreur: null })}
              >
                Fermer
              </button>
            </div>
          </div>
        </DialogPanel>
      ) : null}
    </div>
  );
}
