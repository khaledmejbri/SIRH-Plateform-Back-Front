import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  getEvaluationDetailMobile,
  getEvaluationEtatValidationManager,
  getEvaluationQuestionsGenerales,
  messageEquipeErreur,
  repondreCompetenceTechniqueManager,
  repondreQuestionGeneraleManager,
  statutHttp,
  validerEvaluationManager,
  type EtatValidationManagerDto,
  type EvaluationDetailMobileDto,
  type EvaluationDetailQuestion,
  type QuestionGeneraleMobileDto,
  type SkillLevel,
} from '../../api/equipePortailApi';
import { useConfirm } from '../../components/ConfirmDialog';
import { ErrorAlert, LoadingState, PageHeader } from '../../components/ui';
import { formatDateHeure, formatNombre, TIRET } from '../../utils/format';

export const SKILL_LEVELS: ReadonlyArray<{ score: number; code: SkillLevel; libelle: string }> = [
  { score: 1, code: 'DEBUTANT', libelle: '1 · Débutant' },
  { score: 2, code: 'SUPERVISE', libelle: '2 · Supervisé' },
  { score: 3, code: 'AUTONOME', libelle: '3 · Autonome' },
  { score: 4, code: 'AVANCE', libelle: '4 · Avancé' },
  { score: 5, code: 'EXPERT', libelle: '5 · Expert' },
];

export function scoreVersSkillLevel(score: number): SkillLevel {
  return SKILL_LEVELS.find((s) => s.score === score)?.code ?? 'DEBUTANT';
}

type BrouillonQuestion = {
  note?: number;
  reponse: string;
  commentaire: string;
  enCours?: boolean;
  enregistre?: boolean;
  erreur?: string | null;
};

type Props = {
  initialDetail?: EvaluationDetailMobileDto | null;
  initialEtat?: EtatValidationManagerDto | null;
  initialMetaQuestions?: QuestionGeneraleMobileDto[];
  initialInaccessible?: boolean;
};

export default function EquipeEvaluationDetailPage({
  initialDetail = null,
  initialEtat = null,
  initialMetaQuestions,
  initialInaccessible = false,
}: Props = {}) {
  const { id = '' } = useParams<{ id: string }>();
  const confirm = useConfirm();

  const [detail, setDetail] = useState<EvaluationDetailMobileDto | null>(initialDetail);
  const [etat, setEtat] = useState<EtatValidationManagerDto | null>(initialEtat);
  const [metaQuestions, setMetaQuestions] = useState<Map<string, QuestionGeneraleMobileDto>>(
    () => new Map((initialMetaQuestions ?? []).map((q) => [q.identifiant, q])),
  );

  const [loading, setLoading] = useState(!initialDetail && !initialInaccessible);
  const [inaccessible, setInaccessible] = useState(initialInaccessible);
  const [erreur, setErreur] = useState<string | null>(null);
  const [messageSucces, setMessageSucces] = useState<string | null>(null);
  const [erreurValidation, setErreurValidation] = useState<string | null>(null);

  const [brouillonsGen, setBrouillonsGen] = useState<Record<string, BrouillonQuestion>>({});
  const [brouillonsTech, setBrouillonsTech] = useState<Record<string, BrouillonQuestion>>({});

  const monteRef = useRef(true);
  const reqIdRef = useRef(0);
  const prevIdRef = useRef(id);
  useEffect(() => {
    monteRef.current = true;
    return () => {
      monteRef.current = false;
    };
  }, []);

  useEffect(() => {
    if (prevIdRef.current === id) return;
    prevIdRef.current = id;
    reqIdRef.current += 1;
    setDetail(null);
    setEtat(null);
    setMetaQuestions(new Map());
    setBrouillonsGen({});
    setBrouillonsTech({});
    setErreur(null);
    setMessageSucces(null);
    setInaccessible(false);
  }, [id]);

  const initialiserBrouillons = useCallback((d: EvaluationDetailMobileDto) => {
    const gen: Record<string, BrouillonQuestion> = {};
    for (const q of d.questionsGenerales) {
      gen[q.questionId] = {
        note: q.noteResponsable ?? undefined,
        reponse: q.reponseResponsable ?? '',
        commentaire: q.commentaireResponsable ?? '',
      };
    }
    setBrouillonsGen(gen);

    const tech: Record<string, BrouillonQuestion> = {};
    for (const q of d.competencesTechniques) {
      tech[q.questionId] = {
        note: q.noteResponsable ?? undefined,
        reponse: q.reponseResponsable ?? '',
        commentaire: q.commentaireResponsable ?? '',
      };
    }
    setBrouillonsTech(tech);
  }, []);

  const chargerTout = useCallback(async () => {
    if (!id) return;
    const reqId = ++reqIdRef.current;
    setLoading(true);
    setErreur(null);
    setInaccessible(false);
    try {
      const [d, et] = await Promise.all([
        getEvaluationDetailMobile(id),
        getEvaluationEtatValidationManager(id),
      ]);
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      setDetail(d);
      setEtat(et);
      initialiserBrouillons(d);

      // Best-effort pour enrichir labelsEchelle / optionsReponses
      void getEvaluationQuestionsGenerales(id)
        .then((qs) => {
          if (monteRef.current && reqId === reqIdRef.current) {
            setMetaQuestions(new Map(qs.map((q) => [q.identifiant, q])));
          }
        })
        .catch(() => undefined);
    } catch (e) {
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      const st = statutHttp(e);
      if (st === 403 || st === 404) {
        setInaccessible(true);
      } else {
        setErreur(messageEquipeErreur(e, 'Impossible de charger cette évaluation.'));
      }
    } finally {
      if (monteRef.current && reqId === reqIdRef.current) setLoading(false);
    }
  }, [id, initialiserBrouillons]);

  useEffect(() => {
    if (initialDetail) {
      initialiserBrouillons(initialDetail);
      return;
    }
    if (initialInaccessible) return;
    void chargerTout();
  }, [chargerTout, initialDetail, initialInaccessible, initialiserBrouillons]);

  useEffect(() => {
    if (detail) {
      document.title = `${detail.collaborateurNom} — ${detail.campagneNom} — RH-Évènement`;
    }
  }, [detail]);

  const rafraichirEtatEtDetail = useCallback(async () => {
    if (!id) return;
    const reqId = ++reqIdRef.current;
    const [d, et] = await Promise.all([
      getEvaluationDetailMobile(id),
      getEvaluationEtatValidationManager(id),
    ]);
    if (!monteRef.current || reqId !== reqIdRef.current) return;
    setDetail(d);
    setEtat(et);
  }, [id]);

  const lectureSeule = Boolean(
    etat?.dejaValidee || detail?.statut === 'VALIDEE' || detail?.statut === 'ARCHIVEE',
  );

  const sectionsGenerales = useMemo(() => {
    const groupes = new Map<string, EvaluationDetailQuestion[]>();
    for (const q of detail?.questionsGenerales ?? []) {
      const sec = q.section?.trim() || 'Questions générales';
      const arr = groupes.get(sec) ?? [];
      arr.push(q);
      groupes.set(sec, arr);
    }
    return [...groupes.entries()];
  }, [detail?.questionsGenerales]);

  const manquantesSet = useMemo(
    () => new Set((etat?.competencesManquantes ?? []).map((c) => c.questionId)),
    [etat?.competencesManquantes],
  );

  async function enregistrerQuestionGenerale(q: EvaluationDetailQuestion) {
    const b = brouillonsGen[q.questionId] ?? { reponse: '', commentaire: '' };
    const meta = metaQuestions.get(q.questionId);
    const estNote = q.type === 'RATING' || q.type === 'SCALE';
    const note = b.note;
    let reponse = b.reponse.trim();

    if (estNote) {
      if (!note || note < 1 || note > 5) {
        setBrouillonsGen((p) => ({
          ...p,
          [q.questionId]: { ...b, erreur: 'Sélectionnez une note entre 1 et 5.' },
        }));
        return;
      }
      const libEchelle = meta?.labelsEchelle?.[note - 1];
      reponse = libEchelle?.trim() || String(note);
    } else if (!reponse) {
      setBrouillonsGen((p) => ({
        ...p,
        [q.questionId]: { ...b, erreur: 'La réponse est obligatoire.' },
      }));
      return;
    }

    setBrouillonsGen((p) => ({
      ...p,
      [q.questionId]: { ...b, enCours: true, enregistre: false, erreur: null },
    }));
    try {
      await repondreQuestionGeneraleManager(id, {
        questionId: q.questionId,
        reponse,
        note,
        commentaire: b.commentaire.trim() || undefined,
      });
      await rafraichirEtatEtDetail();
      if (!monteRef.current) return;
      setBrouillonsGen((p) => ({
        ...p,
        [q.questionId]: { ...p[q.questionId], reponse, enCours: false, enregistre: true, erreur: null },
      }));
    } catch (e) {
      if (!monteRef.current) return;
      setBrouillonsGen((p) => ({
        ...p,
        [q.questionId]: {
          ...p[q.questionId],
          enCours: false,
          enregistre: false,
          erreur: messageEquipeErreur(e, 'Erreur lors de l’enregistrement.'),
        },
      }));
    }
  }

  async function enregistrerCompetence(q: EvaluationDetailQuestion, scoreForce?: number) {
    const b = brouillonsTech[q.questionId] ?? { reponse: '', commentaire: '' };
    const note = scoreForce ?? b.note;
    if (!note || note < 1 || note > 5) {
      setBrouillonsTech((p) => ({
        ...p,
        [q.questionId]: { ...b, erreur: 'Sélectionnez un niveau entre 1 et 5 étoiles.' },
      }));
      return;
    }
    const niveau = scoreVersSkillLevel(note);

    setBrouillonsTech((p) => ({
      ...p,
      [q.questionId]: { ...b, note, enCours: true, enregistre: false, erreur: null },
    }));
    try {
      await repondreCompetenceTechniqueManager(id, {
        questionId: q.questionId,
        niveau,
        commentaire: b.commentaire.trim() || undefined,
      });
      await rafraichirEtatEtDetail();
      if (!monteRef.current) return;
      setBrouillonsTech((p) => ({
        ...p,
        [q.questionId]: { ...p[q.questionId], note, enCours: false, enregistre: true, erreur: null },
      }));
    } catch (e) {
      if (!monteRef.current) return;
      setBrouillonsTech((p) => ({
        ...p,
        [q.questionId]: {
          ...p[q.questionId],
          enCours: false,
          enregistre: false,
          erreur: messageEquipeErreur(e, 'Erreur lors de l’enregistrement.'),
        },
      }));
    }
  }

  async function validerDefinitivement() {
    if (!detail) return;
    setErreurValidation(null);
    const ok = await confirm({
      title: 'Valider définitivement l’évaluation ?',
      message: `Cette action clôturera votre notation pour ${detail.collaborateurNom} (${detail.campagneNom}) et rendra le score consolidé visible.`,
      confirmLabel: 'Valider définitivement',
      envoyer: async () => {
        await validerEvaluationManager(id);
      },
    });
    if (ok) {
      setMessageSucces('Évaluation validée définitivement.');
      await rafraichirEtatEtDetail();
    }
  }

  if (loading) {
    return (
      <div className="page">
        <LoadingState />
      </div>
    );
  }

  if (inaccessible) {
    return (
      <div className="panel empty access-denied">
        <h1 className="page__title">Évaluation inaccessible ou introuvable</h1>
        <p className="muted">Vous n’avez pas les droits pour consulter ou noter cette évaluation.</p>
        <p className="empty__action">
          <Link className="btn btn--primary" to="/app/equipe/evaluations">Retour aux évaluations</Link>
        </p>
      </div>
    );
  }

  if (erreur || !detail) {
    return (
      <div className="page">
        <ErrorAlert>
          {erreur ?? 'Évaluation indisponible.'}{' '}
          <button type="button" className="btn btn--secondary btn--sm" onClick={() => void chargerTout()}>
            Réessayer
          </button>
        </ErrorAlert>
      </div>
    );
  }

  return (
    <div className="page">
      <nav aria-label="Fil d'Ariane" className="small muted" style={{ marginBottom: 8 }}>
        <Link to="/app/equipe/evaluations">Évaluations</Link> ›{' '}
        <span>{detail.collaborateurNom} — {detail.campagneNom}</span>
      </nav>

      <PageHeader
        title={`${detail.collaborateurNom} — ${detail.campagneNom}`}
        lead={[detail.collaborateurPoste, detail.familleMetierLibelle, detail.niveauSenioriteLibelle]
          .filter(Boolean)
          .join(' · ') || undefined}
      />

      {messageSucces ? (
        <div className="alert alert--success" role="status" style={{ marginBottom: 14 }}>
          {messageSucces}
        </div>
      ) : null}

      {/* En-tête & Synthèse */}
      <div className="panel" style={{ padding: 16, marginBottom: 18 }}>
        <dl style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: '10px 16px', margin: 0 }}>
          <div>
            <dt className="small muted">Statut</dt>
            <dd style={{ margin: 0 }}>
              <span className={`badge ${lectureSeule ? 'badge--success' : 'badge--info'}`}>{detail.statut}</span>
            </dd>
          </div>
          <div>
            <dt className="small muted">Score consolidé</dt>
            <dd style={{ margin: 0 }}>
              <strong>{detail.scoreSur20 != null ? `${detail.scoreSur20} / 20` : TIRET}</strong>
              {detail.scores?.appreciationLibelle ? ` (${detail.scores.appreciationLibelle})` : ''}
            </dd>
          </div>
          <div>
            <dt className="small muted">Moyennes</dt>
            <dd style={{ margin: 0 }} className="small">
              Collab. : {formatNombre(detail.scores?.moyenneCollaborateur, 2)} · Resp. :{' '}
              {formatNombre(detail.scores?.moyenneResponsable, 2)}
            </dd>
          </div>
          <div>
            <dt className="small muted">Validation collaborateur</dt>
            <dd style={{ margin: 0 }}>{formatDateHeure(detail.validationCollaborateurLe)}</dd>
          </div>
          <div>
            <dt className="small muted">Validation responsable</dt>
            <dd style={{ margin: 0 }}>{formatDateHeure(detail.validationSuperieurLe)}</dd>
          </div>
        </dl>
      </div>

      {/* Section 1 : Questions générales */}
      <div className="panel" style={{ padding: 16, marginBottom: 18 }}>
        <h2 style={{ marginTop: 0 }}>Questions générales</h2>
        {detail.questionsGenerales.length === 0 ? (
          <p className="small muted">Aucune question générale sur cette évaluation.</p>
        ) : (
          sectionsGenerales.map(([sec, questions]) => (
            <div key={sec} style={{ marginBottom: 18 }}>
              <h3 style={{ fontSize: '1rem', marginBottom: 10 }}>{sec}</h3>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
                {questions.map((q) => {
                  const collabARepondu =
                    q.reponseCollaborateur != null || q.noteCollaborateur != null;
                  const meta = metaQuestions.get(q.questionId);
                  const b = brouillonsGen[q.questionId] ?? {
                    note: q.noteResponsable ?? undefined,
                    reponse: q.reponseResponsable ?? '',
                    commentaire: q.commentaireResponsable ?? '',
                  };
                  const desactive = lectureSeule || !collabARepondu || Boolean(b.enCours);
                  const estNote = q.type === 'RATING' || q.type === 'SCALE';

                  return (
                    <div key={q.questionId} className="card" style={{ padding: 14 }}>
                      <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8, flexWrap: 'wrap' }}>
                        <strong>{q.libelle}</strong>
                        {!collabARepondu ? (
                          <span className="badge badge--warning">
                            En attente de la réponse du collaborateur
                          </span>
                        ) : null}
                      </div>

                      <div className="small muted" style={{ marginTop: 6 }}>
                        Auto-évaluation collaborateur :{' '}
                        <strong>
                          {q.noteCollaborateur != null ? `${q.noteCollaborateur}/5` : ''}
                          {q.noteCollaborateur != null && q.reponseCollaborateur ? ' — ' : ''}
                          {q.reponseCollaborateur ?? (q.noteCollaborateur == null ? TIRET : '')}
                        </strong>
                      </div>

                      <div style={{ marginTop: 10, display: 'flex', flexDirection: 'column', gap: 8 }}>
                        {estNote ? (
                          <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }} role="group" aria-label={`Note pour ${q.libelle}`}>
                            {[1, 2, 3, 4, 5].map((n) => {
                              const lib = meta?.labelsEchelle?.[n - 1];
                              const actif = b.note === n;
                              return (
                                <button
                                  key={n}
                                  type="button"
                                  disabled={desactive}
                                  className={`btn btn--sm ${actif ? 'btn--primary' : 'btn--secondary'}`}
                                  onClick={() =>
                                    setBrouillonsGen((p) => ({
                                      ...p,
                                      [q.questionId]: { ...b, note: n, erreur: null, enregistre: false },
                                    }))
                                  }
                                >
                                  {n}{lib ? ` · ${lib}` : ''}
                                </button>
                              );
                            })}
                          </div>
                        ) : meta?.optionsReponses && meta.optionsReponses.length > 0 ? (
                          <select
                            className="field-input"
                            disabled={desactive}
                            value={b.reponse}
                            onChange={(e) =>
                              setBrouillonsGen((p) => ({
                                ...p,
                                [q.questionId]: { ...b, reponse: e.target.value, erreur: null, enregistre: false },
                              }))
                            }
                          >
                            <option value="">Sélectionner…</option>
                            {meta.optionsReponses.map((opt) => (
                              <option key={opt} value={opt}>{opt}</option>
                            ))}
                          </select>
                        ) : (
                          <textarea
                            className="field-input field-input--area"
                            rows={2}
                            disabled={desactive}
                            placeholder="Votre évaluation…"
                            value={b.reponse}
                            onChange={(e) =>
                              setBrouillonsGen((p) => ({
                                ...p,
                                [q.questionId]: { ...b, reponse: e.target.value, erreur: null, enregistre: false },
                              }))
                            }
                          />
                        )}

                        <input
                          type="text"
                          className="field-input"
                          disabled={desactive}
                          placeholder="Commentaire responsable (facultatif)…"
                          value={b.commentaire}
                          onChange={(e) =>
                            setBrouillonsGen((p) => ({
                              ...p,
                              [q.questionId]: { ...b, commentaire: e.target.value, enregistre: false },
                            }))
                          }
                        />

                        {b.erreur ? <p className="field-error" style={{ margin: 0 }}>{b.erreur}</p> : null}

                        {!lectureSeule && collabARepondu ? (
                          <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                            <button
                              type="button"
                              className="btn btn--secondary btn--sm"
                              disabled={desactive}
                              onClick={() => void enregistrerQuestionGenerale(q)}
                            >
                              {b.enCours ? 'Enregistrement…' : 'Enregistrer'}
                            </button>
                            {b.enregistre ? <span className="small" style={{ color: 'var(--success, #15803d)' }}>Enregistré ✓</span> : null}
                          </div>
                        ) : null}
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          ))
        )}
      </div>

      {/* Section 2 : Compétences techniques */}
      <div className="panel" style={{ padding: 16, marginBottom: 18 }}>
        <h2 style={{ marginTop: 0 }}>Compétences techniques</h2>
        {detail.competencesTechniques.length === 0 ? (
          <p className="small muted">Aucune compétence technique associée à ce profil.</p>
        ) : (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
            {detail.competencesTechniques.map((q) => {
              const collabARepondu =
                q.noteCollaborateur != null || q.reponseCollaborateur != null;
              const b = brouillonsTech[q.questionId] ?? {
                note: q.noteResponsable ?? undefined,
                reponse: q.reponseResponsable ?? '',
                commentaire: q.commentaireResponsable ?? '',
              };
              const desactive = lectureSeule || !collabARepondu || Boolean(b.enCours);
              const manquante = manquantesSet.has(q.questionId);

              return (
                <div key={q.questionId} className="card" style={{ padding: 14 }}>
                  <div style={{ display: 'flex', justifyContent: 'space-between', gap: 8, flexWrap: 'wrap' }}>
                    <strong>{q.libelle}</strong>
                    <div style={{ display: 'flex', gap: 6 }}>
                      {manquante && !lectureSeule ? (
                        <span className="badge badge--warning">À noter</span>
                      ) : null}
                      {!collabARepondu ? (
                        <span className="badge badge--default">
                          En attente d’auto-évaluation collaborateur
                        </span>
                      ) : null}
                    </div>
                  </div>

                  <div className="small muted" style={{ marginTop: 6 }}>
                    Auto-évaluation collaborateur :{' '}
                    <strong>
                      {q.noteCollaborateur != null
                        ? `${'★'.repeat(q.noteCollaborateur)}${'☆'.repeat(5 - q.noteCollaborateur)} (${q.noteCollaborateur}/5)`
                        : q.reponseCollaborateur ?? TIRET}
                    </strong>
                  </div>

                  <div style={{ marginTop: 10, display: 'flex', flexDirection: 'column', gap: 8 }}>
                    <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }} role="group" aria-label={`Niveau technique pour ${q.libelle}`}>
                      {SKILL_LEVELS.map((lvl) => {
                        const actif = b.note === lvl.score;
                        return (
                          <button
                            key={lvl.code}
                            type="button"
                            disabled={desactive}
                            className={`btn btn--sm ${actif ? 'btn--primary' : 'btn--secondary'}`}
                            onClick={() =>
                              setBrouillonsTech((p) => ({
                                ...p,
                                [q.questionId]: { ...b, note: lvl.score, erreur: null, enregistre: false },
                              }))
                            }
                          >
                            {'★'.repeat(lvl.score)} {lvl.libelle}
                          </button>
                        );
                      })}
                    </div>

                    <input
                      type="text"
                      className="field-input"
                      disabled={desactive}
                      placeholder="Commentaire sur la compétence (facultatif)…"
                      value={b.commentaire}
                      onChange={(e) =>
                        setBrouillonsTech((p) => ({
                          ...p,
                          [q.questionId]: { ...b, commentaire: e.target.value, enregistre: false },
                        }))
                      }
                    />

                    {b.erreur ? <p className="field-error" style={{ margin: 0 }}>{b.erreur}</p> : null}

                    {!lectureSeule && collabARepondu ? (
                      <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                        <button
                          type="button"
                          className="btn btn--secondary btn--sm"
                          disabled={desactive}
                          onClick={() => void enregistrerCompetence(q)}
                        >
                          {b.enCours ? 'Enregistrement…' : 'Enregistrer'}
                        </button>
                        {b.enregistre ? <span className="small" style={{ color: 'var(--success, #15803d)' }}>Enregistré ✓</span> : null}
                      </div>
                    ) : null}
                  </div>
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* Section 3 : Validation finale responsable (D-E10) */}
      <div className="panel" style={{ padding: 16 }}>
        <h2 style={{ marginTop: 0 }}>Validation finale responsable</h2>
        {erreurValidation ? <ErrorAlert>{erreurValidation}</ErrorAlert> : null}

        {etat?.dejaValidee ? (
          <div className="alert alert--success" role="status">
            Évaluation validée le {formatDateHeure(detail.validationSuperieurLe)}.
          </div>
        ) : etat && !etat.collaborateurAValide ? (
          <div className="alert alert--info" role="status">
            Le collaborateur n’a pas encore validé son évaluation. Vous pourrez valider dès qu’il l’aura soumise.
          </div>
        ) : null}

        {etat && !etat.dejaValidee && etat.nbCompetencesManquantes > 0 ? (
          <div className="alert alert--warning" role="status" style={{ marginTop: 10 }}>
            <strong>Compétences techniques restant à noter ({etat.nbCompetencesManquantes}) :</strong>
            <ul style={{ margin: '6px 0 0', paddingLeft: 20 }}>
              {etat.competencesManquantes.map((c) => (
                <li key={c.questionId}>{c.libelle}</li>
              ))}
            </ul>
          </div>
        ) : null}

        {!etat?.dejaValidee ? (
          <div style={{ marginTop: 12 }}>
            <button
              type="button"
              className="btn btn--primary"
              disabled={!etat?.peutValider}
              onClick={() => void validerDefinitivement()}
            >
              Valider définitivement l’évaluation
            </button>
          </div>
        ) : null}
      </div>
    </div>
  );
}
