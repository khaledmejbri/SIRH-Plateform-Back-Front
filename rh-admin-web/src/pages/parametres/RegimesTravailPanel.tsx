import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import { PresenceApiError } from '../../api/presenceApi';
import {
  archiverRegimeTravail,
  creerRegimeTravail,
  definirRegimeDefaut,
  getCatalogueRegimes,
  JOURS_SEMAINE_ORDRE,
  messageRegimeErreur,
  modifierRegimeTravail,
  reactiverRegimeTravail,
  supprimerRegimeTravail,
  type JourSemaineRegime,
  type ModeCalculRegime,
  type RegimeTravailRequest,
  type RegimeTravailResponse,
} from '../../api/regimesApi';
import { useConfirm } from '../../components/ConfirmDialog';
import { EmptyState, LoadingState } from '../../components/ui';
import { formatNombre } from '../../utils/format';

type Props = {
  lectureSeule: boolean;
  /** Optionnel : liste initiale pour tests/SSR. */
  initialRegimes?: RegimeTravailResponse[];
};

type Bandeau = { genre: 'succes' | 'erreur'; message: string };

const JOURS_DEFAUT_HEBDO: JourSemaineRegime[] = ['LUN', 'MAR', 'MER', 'JEU', 'VEN', 'SAM'];

export function libelleModeRegime(r: Pick<RegimeTravailResponse, 'mode_calcul' | 'heures_hebdomadaires' | 'forfait_jours_mensuel'>): string {
  if (r.mode_calcul === 'FORFAIT_JOURS') {
    return `Forfait (${r.forfait_jours_mensuel ?? 26} j)`;
  }
  return `Hebdomadaire (${formatNombre(r.heures_hebdomadaires, 2)} h)`;
}

export function calculerHeuresJourDefaut(
  mode: ModeCalculRegime,
  heuresHebdo: number,
  nbJoursOuvres: number,
): number {
  if (mode === 'FORFAIT_JOURS') return 8;
  if (!Number.isFinite(heuresHebdo) || heuresHebdo <= 0 || nbJoursOuvres <= 0) return 8;
  return Math.round((heuresHebdo / nbJoursOuvres) * 100) / 100;
}

export function validerRegimeForm(form: RegimeTravailRequest, estCreation: boolean): string | null {
  if (estCreation) {
    const code = form.code.trim().toUpperCase();
    if (!/^[A-Z0-9_-]{2,40}$/.test(code)) {
      return 'Le code doit contenir 2 à 40 caractères (lettres majuscules, chiffres, _ ou -).';
    }
  }
  const lib = form.libelle.trim();
  if (lib.length < 2 || lib.length > 120) {
    return 'Le libellé doit contenir entre 2 et 120 caractères.';
  }
  if (!form.jours_ouvres || form.jours_ouvres.length === 0) {
    return 'Sélectionnez au moins un jour ouvré.';
  }
  if (form.mode_calcul === 'HEBDOMADAIRE') {
    if (form.heures_hebdomadaires == null || !Number.isFinite(form.heures_hebdomadaires) || form.heures_hebdomadaires < 1 || form.heures_hebdomadaires > 84) {
      return 'Les heures hebdomadaires doivent être comprises entre 1 et 84 h.';
    }
  } else {
    if (form.forfait_jours_mensuel == null || !Number.isInteger(form.forfait_jours_mensuel) || form.forfait_jours_mensuel < 1 || form.forfait_jours_mensuel > 31) {
      return 'Le forfait jours mensuel doit être un entier entre 1 et 31.';
    }
  }
  if (!Number.isFinite(form.heures_jour_reference) || form.heures_jour_reference < 1 || form.heures_jour_reference > 24) {
    return 'La durée journalière de référence doit être comprise entre 1 et 24 h.';
  }
  if (!Number.isFinite(form.plafond_mensuel_heures) || form.plafond_mensuel_heures < 1 || form.plafond_mensuel_heures > 350) {
    return 'Le plafond mensuel doit être compris entre 1 et 350 h.';
  }
  if (!Number.isFinite(form.seuil_jour_travaille_heures) || form.seuil_jour_travaille_heures < 0 || form.seuil_jour_travaille_heures > 24) {
    return 'Le seuil de jour travaillé doit être compris entre 0 et 24 h.';
  }
  return null;
}

export function RegimeTravailForm({
  regime,
  onAnnuler,
  onEnregistre,
}: {
  regime?: RegimeTravailResponse;
  onAnnuler: () => void;
  onEnregistre: (message: string) => Promise<void> | void;
}) {
  const estCreation = !regime;
  const modeFige = !!regime && regime.nb_affectations > 0;

  const [code, setCode] = useState(regime?.code ?? '');
  const [libelle, setLibelle] = useState(regime?.libelle ?? '');
  const [description, setDescription] = useState(regime?.description ?? '');
  const [modeCalcul, setModeCalcul] = useState<ModeCalculRegime>(regime?.mode_calcul ?? 'HEBDOMADAIRE');
  const [heuresHebdo, setHeuresHebdo] = useState<string>(
    regime?.heures_hebdomadaires != null ? String(regime.heures_hebdomadaires) : '48',
  );
  const [forfaitJours, setForfaitJours] = useState<string>(
    regime?.forfait_jours_mensuel != null ? String(regime.forfait_jours_mensuel) : '26',
  );
  const [joursOuvres, setJoursOuvres] = useState<JourSemaineRegime[]>(
    regime?.jours_ouvres && regime.jours_ouvres.length > 0 ? regime.jours_ouvres : JOURS_DEFAUT_HEBDO,
  );
  const [heuresJourRef, setHeuresJourRef] = useState<string>(
    regime ? String(regime.heures_jour_reference) : '8',
  );
  const [heuresJourModifieManuellement, setHeuresJourModifieManuellement] = useState<boolean>(!!regime);
  const [plafondMensuel, setPlafondMensuel] = useState<string>(
    regime ? String(regime.plafond_mensuel_heures) : '208',
  );
  const [seuilJourTravaille, setSeuilJourTravaille] = useState<string>(
    regime ? String(regime.seuil_jour_travaille_heures) : '6',
  );
  const [genereHeuresSup, setGenereHeuresSup] = useState<boolean>(
    regime ? regime.genere_heures_sup : true,
  );
  const [erreur, setErreur] = useState<string | null>(null);
  const [envoi, setEnvoi] = useState(false);

  // Recalcule heures_jour_reference automatiquement tant que l'utilisateur ne l'a pas surchargé.
  function majAutoHeuresJour(mode: ModeCalculRegime, hHebdoStr: string, jours: JourSemaineRegime[]) {
    if (heuresJourModifieManuellement) return;
    const calc = calculerHeuresJourDefaut(mode, Number(hHebdoStr.replace(',', '.')), jours.length);
    setHeuresJourRef(String(calc));
  }

  function changerMode(nouveauMode: ModeCalculRegime) {
    setModeCalcul(nouveauMode);
    if (nouveauMode === 'FORFAIT_JOURS') {
      setGenereHeuresSup(false);
    } else {
      setGenereHeuresSup(true);
    }
    majAutoHeuresJour(nouveauMode, heuresHebdo, joursOuvres);
  }

  function basculerJour(j: JourSemaineRegime) {
    const suivant = joursOuvres.includes(j)
      ? joursOuvres.filter((x) => x !== j)
      : JOURS_SEMAINE_ORDRE.map((o) => o.code).filter((c) => c === j || joursOuvres.includes(c));
    setJoursOuvres(suivant);
    majAutoHeuresJour(modeCalcul, heuresHebdo, suivant);
  }

  async function soumettre(e: FormEvent) {
    e.preventDefault();
    setErreur(null);

    const payload: RegimeTravailRequest = {
      code: (regime ? regime.code : code).trim().toUpperCase(),
      libelle: libelle.trim(),
      description: description.trim() ? description.trim() : null,
      mode_calcul: modeCalcul,
      heures_hebdomadaires: modeCalcul === 'HEBDOMADAIRE' ? Number(heuresHebdo.replace(',', '.')) : null,
      forfait_jours_mensuel: modeCalcul === 'FORFAIT_JOURS' ? Number(forfaitJours) : null,
      heures_jour_reference: Number(heuresJourRef.replace(',', '.')),
      plafond_mensuel_heures: Number(plafondMensuel.replace(',', '.')),
      seuil_jour_travaille_heures: Number(seuilJourTravaille.replace(',', '.')),
      jours_ouvres: joursOuvres,
      genere_heures_sup: modeCalcul === 'FORFAIT_JOURS' ? false : genereHeuresSup,
      version: regime?.version,
    };

    const msgValidation = validerRegimeForm(payload, estCreation);
    if (msgValidation) {
      setErreur(msgValidation);
      return;
    }

    setEnvoi(true);
    try {
      if (estCreation) {
        await creerRegimeTravail(payload);
        await onEnregistre('Régime de travail créé.');
      } else {
        await modifierRegimeTravail(regime.id, payload);
        await onEnregistre('Régime de travail mis à jour.');
      }
    } catch (err) {
      setErreur(messageRegimeErreur(err, 'Impossible d’enregistrer le régime.'));
    } finally {
      setEnvoi(false);
    }
  }

  return (
    <form
      onSubmit={(e) => void soumettre(e)}
      className="panel"
      style={{
        border: '1px solid var(--color-border, #d8dee9)',
        borderRadius: 8,
        padding: 16,
        marginBottom: 16,
        background: 'var(--color-surface-subtle, #f8fafc)',
      }}
      aria-label={estCreation ? 'Nouveau régime de travail' : `Modifier le régime ${regime.libelle}`}
    >
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', marginBottom: 12 }}>
        <h4 style={{ margin: 0 }}>
          {estCreation ? 'Nouveau régime de travail' : `Modifier « ${regime.libelle} »`}
        </h4>
        <button type="button" className="btn btn--ghost btn--sm" onClick={onAnnuler} disabled={envoi}>
          Fermer
        </button>
      </div>

      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(210px, 1fr))', gap: 12 }}>
        <div>
          <label htmlFor="reg-code" className="field-label">Code *</label>
          <input
            id="reg-code"
            className="field-input"
            value={code}
            disabled={!estCreation || envoi}
            maxLength={40}
            placeholder="REGIME_50H"
            onChange={(e) => setCode(e.target.value.toUpperCase())}
            required
          />
          {!estCreation ? <span className="muted small">Code immuable après création.</span> : null}
        </div>

        <div>
          <label htmlFor="reg-libelle" className="field-label">Libellé *</label>
          <input
            id="reg-libelle"
            className="field-input"
            value={libelle}
            disabled={envoi}
            maxLength={120}
            placeholder="Régime 50 h / semaine"
            onChange={(e) => setLibelle(e.target.value)}
            required
          />
        </div>

        <div>
          <label htmlFor="reg-mode" className="field-label">Mode de calcul *</label>
          <select
            id="reg-mode"
            className="field-input"
            value={modeCalcul}
            disabled={modeFige || envoi}
            onChange={(e) => changerMode(e.target.value as ModeCalculRegime)}
          >
            <option value="HEBDOMADAIRE">Hebdomadaire (heures/semaine)</option>
            <option value="FORFAIT_JOURS">Forfait jours mensuel (cadres)</option>
          </select>
          {modeFige ? <span className="muted small">Mode figé : déjà affecté.</span> : null}
        </div>

        {modeCalcul === 'HEBDOMADAIRE' ? (
          <div>
            <label htmlFor="reg-heures-hebdo" className="field-label">Heures hebdomadaires *</label>
            <input
              id="reg-heures-hebdo"
              type="number"
              step="0.25"
              min="1"
              max="84"
              className="field-input"
              value={heuresHebdo}
              disabled={envoi}
              onChange={(e) => {
                setHeuresHebdo(e.target.value);
                majAutoHeuresJour('HEBDOMADAIRE', e.target.value, joursOuvres);
              }}
              required
            />
          </div>
        ) : (
          <div>
            <label htmlFor="reg-forfait-jours" className="field-label">Forfait jours mensuel *</label>
            <input
              id="reg-forfait-jours"
              type="number"
              step="1"
              min="1"
              max="31"
              className="field-input"
              value={forfaitJours}
              disabled={envoi}
              onChange={(e) => setForfaitJours(e.target.value)}
              required
            />
          </div>
        )}

        <div>
          <label htmlFor="reg-heures-jour" className="field-label">Heures / jour de référence *</label>
          <input
            id="reg-heures-jour"
            type="number"
            step="0.01"
            min="1"
            max="24"
            className="field-input"
            value={heuresJourRef}
            disabled={envoi}
            onChange={(e) => {
              setHeuresJourModifieManuellement(true);
              setHeuresJourRef(e.target.value);
            }}
            required
          />
        </div>

        <div>
          <label htmlFor="reg-plafond" className="field-label">Plafond mensuel (h) *</label>
          <input
            id="reg-plafond"
            type="number"
            step="0.01"
            min="1"
            max="350"
            className="field-input"
            value={plafondMensuel}
            disabled={envoi}
            onChange={(e) => setPlafondMensuel(e.target.value)}
            required
          />
        </div>

        <div>
          <label htmlFor="reg-seuil" className="field-label">Seuil jour travaillé (&gt; h) *</label>
          <input
            id="reg-seuil"
            type="number"
            step="0.25"
            min="0"
            max="24"
            className="field-input"
            value={seuilJourTravaille}
            disabled={envoi}
            onChange={(e) => setSeuilJourTravaille(e.target.value)}
            required
          />
        </div>
      </div>

      <div style={{ marginTop: 12 }}>
        <span className="field-label">Jours ouvrés *</span>
        <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8, marginTop: 4 }}>
          {JOURS_SEMAINE_ORDRE.map((j) => {
            const coche = joursOuvres.includes(j.code);
            return (
              <label
                key={j.code}
                className={`chip ${coche ? 'chip--info' : ''}`}
                style={{ cursor: envoi ? 'not-allowed' : 'pointer', userSelect: 'none' }}
              >
                <input
                  type="checkbox"
                  checked={coche}
                  disabled={envoi}
                  onChange={() => basculerJour(j.code)}
                  style={{ marginRight: 6 }}
                />
                {j.court}
              </label>
            );
          })}
        </div>
      </div>

      <div style={{ marginTop: 12, display: 'grid', gridTemplateColumns: '1fr auto', gap: 12, alignItems: 'center' }}>
        <div>
          <label htmlFor="reg-desc" className="field-label">Description</label>
          <input
            id="reg-desc"
            className="field-input"
            value={description}
            disabled={envoi}
            maxLength={500}
            placeholder="Précision métier (optionnelle)"
            onChange={(e) => setDescription(e.target.value)}
          />
        </div>

        <label style={{ display: 'flex', alignItems: 'center', gap: 8, paddingTop: 18 }}>
          <input
            type="checkbox"
            checked={modeCalcul === 'FORFAIT_JOURS' ? false : genereHeuresSup}
            disabled={modeCalcul === 'FORFAIT_JOURS' || envoi}
            onChange={(e) => setGenereHeuresSup(e.target.checked)}
          />
          <span>Génère des heures supplémentaires</span>
        </label>
      </div>

      {erreur ? (
        <div className="alert alert--error" role="alert" style={{ marginTop: 12 }}>
          {erreur}
        </div>
      ) : null}

      <div style={{ display: 'flex', gap: 8, justifyContent: 'flex-end', marginTop: 14 }}>
        <button type="button" className="btn btn--ghost" onClick={onAnnuler} disabled={envoi}>
          Annuler
        </button>
        <button type="submit" className="btn btn--primary" disabled={envoi} aria-busy={envoi}>
          {envoi ? 'Enregistrement…' : estCreation ? 'Créer le régime' : 'Enregistrer'}
        </button>
      </div>
    </form>
  );
}

/** Catalogue des régimes de travail hebdomadaires et forfaitaires (D-P29). */
export default function RegimesTravailPanel({ lectureSeule, initialRegimes }: Props) {
  const confirm = useConfirm();
  const [etat, setEtat] = useState<{
    statut: 'chargement' | 'erreur' | 'ok';
    liste: RegimeTravailResponse[];
    message?: string;
  }>(
    initialRegimes
      ? { statut: 'ok', liste: initialRegimes }
      : { statut: 'chargement', liste: [] },
  );
  const [bandeau, setBandeau] = useState<Bandeau | null>(null);
  const [edition, setEdition] = useState<{ regime?: RegimeTravailResponse } | null>(null);
  const monteRef = useRef(true);
  const reqIdRef = useRef(0);

  useEffect(() => {
    monteRef.current = true;
    return () => {
      monteRef.current = false;
    };
  }, []);

  const charger = useCallback(async () => {
    const reqId = ++reqIdRef.current;
    setEtat((e) => ({ ...e, statut: 'chargement' }));
    try {
      const liste = await getCatalogueRegimes();
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      setEtat({ statut: 'ok', liste });
    } catch (err) {
      if (!monteRef.current || reqId !== reqIdRef.current) return;
      setEtat({
        statut: 'erreur',
        liste: [],
        message: messageRegimeErreur(err, 'Impossible de charger les régimes de travail.'),
      });
    }
  }, []);

  useEffect(() => {
    if (initialRegimes) return;
    void charger();
  }, [charger, initialRegimes]);

  async function agir(action: 'defaut' | 'archiver' | 'reactiver' | 'supprimer', r: RegimeTravailResponse) {
    setBandeau(null);
    let echec: unknown = null;
    const titres: Record<typeof action, string> = {
      defaut: `Définir « ${r.libelle} » comme régime par défaut ?`,
      archiver: `Archiver le régime « ${r.libelle} » ?`,
      reactiver: `Réactiver le régime « ${r.libelle} » ?`,
      supprimer: `Supprimer le régime « ${r.libelle} » ?`,
    };
    const messages: Record<typeof action, string> = {
      defaut: 'Ce régime s’appliquera automatiquement à tout collaborateur sans affectation explicite.',
      archiver: 'Ce régime ne pourra plus être sélectionné pour de nouvelles affectations, mais restera conservé pour les calculs historiques.',
      reactiver: 'Ce régime redeviendra sélectionnable pour les affectations.',
      supprimer: 'Cette suppression est définitive.',
    };
    const labels: Record<typeof action, string> = {
      defaut: 'Définir par défaut',
      archiver: 'Archiver',
      reactiver: 'Réactiver',
      supprimer: 'Supprimer',
    };

    const ok = await confirm({
      title: titres[action],
      message: messages[action],
      confirmLabel: labels[action],
      danger: action === 'supprimer',
      envoyer: async () => {
        try {
          if (action === 'defaut') await definirRegimeDefaut(r.id);
          else if (action === 'archiver') await archiverRegimeTravail(r.id);
          else if (action === 'reactiver') await reactiverRegimeTravail(r.id);
          else await supprimerRegimeTravail(r.id);
        } catch (err) {
          echec = err;
          throw err;
        }
      },
      echecDefinitif: () => echec instanceof PresenceApiError && echec.status >= 400 && echec.status < 500,
    });

    if (echec) {
      setBandeau({ genre: 'erreur', message: messageRegimeErreur(echec) });
      await charger();
      return;
    }
    if (ok) {
      const msgOk: Record<typeof action, string> = {
        defaut: `« ${r.libelle} » est désormais le régime par défaut.`,
        archiver: `Régime « ${r.libelle} » archivé.`,
        reactiver: `Régime « ${r.libelle} » réactivé.`,
        supprimer: `Régime « ${r.libelle} » supprimé.`,
      };
      setBandeau({ genre: 'succes', message: msgOk[action] });
      await charger();
    }
  }

  return (
    <section aria-labelledby="param-titre-regimes" className="panel">
      <div className="param-panel__tete">
        <div>
          <h3 id="param-titre-regimes">Régimes de travail</h3>
          <p className="muted small" style={{ margin: '4px 0 0' }}>
            Catalogue des régimes hebdomadaires et forfaitaires utilisés pour le calcul des heures normales et supplémentaires.
          </p>
        </div>
        {!lectureSeule ? (
          <button
            type="button"
            className="btn btn--primary btn--sm"
            onClick={() => {
              setBandeau(null);
              setEdition({});
            }}
          >
            Nouveau régime
          </button>
        ) : null}
      </div>

      {bandeau ? (
        <div
          className={`alert ${bandeau.genre === 'succes' ? 'alert--success' : 'alert--error'}`}
          role={bandeau.genre === 'erreur' ? 'alert' : 'status'}
          style={{ marginBottom: 12 }}
        >
          {bandeau.message}
        </div>
      ) : null}

      {!lectureSeule && edition ? (
        <RegimeTravailForm
          regime={edition.regime}
          onAnnuler={() => setEdition(null)}
          onEnregistre={async (message) => {
            setEdition(null);
            setBandeau({ genre: 'succes', message });
            await charger();
          }}
        />
      ) : null}

      {etat.statut === 'chargement' ? (
        <LoadingState label="Chargement des régimes de travail…" />
      ) : etat.statut === 'erreur' ? (
        <div className="alert alert--error" role="alert">
          {etat.message}{' '}
          <button type="button" className="btn btn--secondary btn--sm" onClick={() => void charger()}>
            Réessayer
          </button>
        </div>
      ) : etat.liste.length === 0 ? (
        <EmptyState icon="inbox" title="Aucun régime configuré">
          Créez un régime de travail pour démarrer le calcul hebdomadaire des heures supplémentaires.
        </EmptyState>
      ) : (
        <div className="table-wrap">
          <table className="data-table">
            <thead>
              <tr>
                <th>Code &amp; Libellé</th>
                <th>Mode</th>
                <th>Jours ouvrés</th>
                <th>Réf. jour / Plafond mois</th>
                <th>Affectations</th>
                <th>Statut</th>
                {!lectureSeule ? <th>Actions</th> : null}
              </tr>
            </thead>
            <tbody>
              {etat.liste.map((r) => (
                <tr key={r.id}>
                  <td>
                    <div>
                      <strong>{r.libelle}</strong>
                    </div>
                    <div className="muted small">
                      <code>{r.code}</code>
                      {r.description ? ` — ${r.description}` : ''}
                    </div>
                  </td>
                  <td>
                    <span className="badge badge--default">{libelleModeRegime(r)}</span>
                    {!r.genere_heures_sup ? (
                      <div className="muted small">0 HS</div>
                    ) : null}
                  </td>
                  <td>
                    <span className="small">{r.jours_ouvres.join(', ')}</span>
                  </td>
                  <td>
                    <span className="small">
                      {formatNombre(r.heures_jour_reference, 2)} h/j · {formatNombre(r.plafond_mensuel_heures, 2)} h/mois
                    </span>
                    <div className="muted small">Seuil jour : &gt; {formatNombre(r.seuil_jour_travaille_heures, 2)} h</div>
                  </td>
                  <td>{r.nb_affectations}</td>
                  <td>
                    <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4 }}>
                      {r.est_defaut ? <span className="badge badge--success">Par défaut</span> : null}
                      {r.actif ? (
                        !r.est_defaut ? <span className="badge badge--info">Actif</span> : null
                      ) : (
                        <span className="badge badge--warning">Archivé</span>
                      )}
                    </div>
                  </td>
                  {!lectureSeule ? (
                    <td>
                      <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }}>
                        <button
                          type="button"
                          className="btn btn--ghost btn--sm"
                          onClick={() => {
                            setBandeau(null);
                            setEdition({ regime: r });
                          }}
                        >
                          Modifier
                        </button>
                        {r.actif && !r.est_defaut ? (
                          <button
                            type="button"
                            className="btn btn--ghost btn--sm"
                            onClick={() => void agir('defaut', r)}
                          >
                            Définir par défaut
                          </button>
                        ) : null}
                        {r.actif && !r.est_defaut ? (
                          <button
                            type="button"
                            className="btn btn--ghost btn--sm"
                            onClick={() => void agir('archiver', r)}
                          >
                            Archiver
                          </button>
                        ) : null}
                        {!r.actif ? (
                          <button
                            type="button"
                            className="btn btn--ghost btn--sm"
                            onClick={() => void agir('reactiver', r)}
                          >
                            Réactiver
                          </button>
                        ) : null}
                        {!r.est_defaut && r.nb_affectations === 0 ? (
                          <button
                            type="button"
                            className="btn btn--ghost btn--sm text-danger"
                            onClick={() => void agir('supprimer', r)}
                          >
                            Supprimer
                          </button>
                        ) : null}
                      </div>
                    </td>
                  ) : null}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </section>
  );
}
