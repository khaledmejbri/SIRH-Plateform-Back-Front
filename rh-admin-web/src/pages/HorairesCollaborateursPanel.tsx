import { FormEvent, useCallback, useEffect, useMemo, useState } from 'react';
import {
  deleteHoraireCollaborateur,
  getHorairesCollaborateurs,
  JOURS_SEMAINE,
  messageErreurCode,
  postHoraireCollaborateur,
  putHoraireCollaborateur,
  TOLERANCES_MINUTES,
  type HoraireCollaborateur,
  type JourSemaine,
} from '../api/presenceApi';
import { getTousCollaborateurs, type CollaborateurRow } from '../api/rhClient';
import BarreFiltres, { ChampDate } from '../components/BarreFiltres';
import { SaisieHeure } from '../components/ChampsFr';
import { useConfirm } from '../components/ConfirmDialog';
import FiltreCollaborateur, { libelleCollaborateur } from '../components/FiltreCollaborateur';
import { EmptyState, ErrorAlert, LoadingState } from '../components/ui';
import { DialogPanel } from '../components/useDialogA11y';
import { LienPersonne } from '../detail/DetailLink';
import { formatDate } from '../utils/format';

export const GARDIEN_NUIT_PRESET = {
  heure_debut: '22:00',
  heure_fin: '06:00',
  tolerance_avant_minutes: 30,
  tolerance_apres_minutes: 30,
} as const;

function libelleJour(jour: JourSemaine): string {
  return JOURS_SEMAINE.find((j) => j.value === jour)?.label ?? jour;
}

function estHoraireNuit(debut: string, fin: string, flag?: boolean): boolean {
  if (flag === true) return true;
  if (!debut || !fin) return false;
  return fin.slice(0, 5) < debut.slice(0, 5);
}

type Props = {
  lectureSeule: boolean;
};

/**
 * Onglet « Horaires spécifiques » (D-P41) : horaires individualisés par collaborateur
 * (ex. gardien de nuit 22:00 – 06:00). Lecture seule pour DIRECTION.
 */
export default function HorairesCollaborateursPanel({ lectureSeule }: Props) {
  const confirm = useConfirm();
  const [horaires, setHoraires] = useState<HoraireCollaborateur[]>([]);
  const [collabs, setCollabs] = useState<CollaborateurRow[]>([]);
  const [collabsLoading, setCollabsLoading] = useState(false);
  const [filtreCollabId, setFiltreCollabId] = useState('');
  const [loading, setLoading] = useState(true);
  const [err, setErr] = useState<string | null>(null);
  const [msg, setMsg] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);

  const [modalOuvert, setModalOuvert] = useState(false);
  const [edition, setEdition] = useState<HoraireCollaborateur | null>(null);

  const collabParId = useMemo(
    () => new Map(collabs.map((c) => [c.identifiant, c])),
    [collabs],
  );

  const charger = useCallback(async () => {
    setLoading(true);
    setErr(null);
    try {
      const liste = await getHorairesCollaborateurs({
        collaborateurId: filtreCollabId || undefined,
      });
      setHoraires(liste);
    } catch (e) {
      setErr(messageErreurCode(e, 'Impossible de charger les horaires spécifiques.'));
      setHoraires([]);
    } finally {
      setLoading(false);
    }
  }, [filtreCollabId]);

  useEffect(() => {
    void charger();
  }, [charger]);

  useEffect(() => {
    setCollabsLoading(true);
    void getTousCollaborateurs()
      .then(setCollabs)
      .catch(() => undefined)
      .finally(() => setCollabsLoading(false));
  }, []);

  function nomCollab(h: HoraireCollaborateur): string {
    if (h.collaborateur_nom) {
      return h.collaborateur_matricule
        ? `${h.collaborateur_nom} (${h.collaborateur_matricule})`
        : h.collaborateur_nom;
    }
    const c = collabParId.get(h.collaborateur_id);
    return c ? libelleCollaborateur(c) : 'Collaborateur introuvable';
  }

  function ouvrirCreation() {
    setEdition(null);
    setModalOuvert(true);
    setMsg(null);
    setErr(null);
  }

  function ouvrirEdition(h: HoraireCollaborateur) {
    setEdition(h);
    setModalOuvert(true);
    setMsg(null);
    setErr(null);
  }

  async function desactiver(h: HoraireCollaborateur) {
    const ok = await confirm({
      title: 'Désactiver l’horaire spécifique',
      message: `Désactiver l’horaire spécifique du ${libelleJour(h.jour_semaine).toLowerCase()} (${h.heure_debut.slice(0, 5)} – ${h.heure_fin.slice(0, 5)}) pour ${nomCollab(h)} ?`,
      confirmLabel: 'Désactiver',
      danger: true,
    });
    if (!ok) return;
    setBusyId(h.id);
    setErr(null);
    setMsg(null);
    try {
      await deleteHoraireCollaborateur(h.id);
      setMsg('Horaire spécifique désactivé.');
      await charger();
    } catch (e) {
      setErr(messageErreurCode(e, 'Impossible de désactiver cet horaire spécifique.'));
    } finally {
      setBusyId(null);
    }
  }

  return (
    <div className="panel">
      <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 10, marginBottom: 12 }}>
        <p className="muted small" style={{ margin: 0 }}>
          Dérogations individuelles à l’horaire du site (ex. gardien de nuit 22:00 – 06:00).
        </p>
        {!lectureSeule ? (
          <button type="button" className="btn btn--primary" onClick={ouvrirCreation}>
            Ajouter un horaire spécifique
          </button>
        ) : null}
      </div>

      <BarreFiltres
        id="horaires-collab"
        nbResultats={horaires.length}
        nbActifs={filtreCollabId ? 1 : 0}
        onReinitialiser={() => setFiltreCollabId('')}
      >
        <FiltreCollaborateur
          id="hc-filtre-collab"
          collaborateurs={collabs}
          valeur={filtreCollabId}
          chargement={collabsLoading}
          onChange={setFiltreCollabId}
        />
      </BarreFiltres>

      {msg ? <div className="alert alert--success" role="status">{msg}</div> : null}
      {err ? (
        <ErrorAlert>
          {err}{' '}
          <button type="button" className="btn btn--ghost btn--sm" onClick={() => void charger()}>
            Réessayer
          </button>
        </ErrorAlert>
      ) : null}

      {loading ? (
        <LoadingState label="Chargement des horaires spécifiques…" />
      ) : horaires.length === 0 && !err ? (
        <EmptyState title="Aucun horaire spécifique">
          {lectureSeule
            ? 'Aucune dérogation horaire enregistrée.'
            : 'Ajoutez un horaire spécifique pour un collaborateur ayant des horaires particuliers (ex. gardien de nuit).'}
        </EmptyState>
      ) : horaires.length > 0 ? (
        <div className="table-wrap">
          <table className="data-table">
            <thead>
              <tr>
                <th>Collaborateur</th>
                <th>Jour</th>
                <th>Plage horaire</th>
                <th>Tolérances</th>
                <th>Validité</th>
                <th>Statut</th>
                {!lectureSeule ? <th>Actions</th> : null}
              </tr>
            </thead>
            <tbody>
              {horaires.map((h) => {
                const nuit = estHoraireNuit(h.heure_debut, h.heure_fin, h.nuit);
                const actif = h.actif !== false;
                return (
                  <tr key={h.id}>
                    <td>
                      {h.collaborateur_nom ? (
                        <LienPersonne
                          id={h.collaborateur_id}
                          nom={h.collaborateur_nom}
                          matricule={h.collaborateur_matricule ?? null}
                        />
                      ) : (
                        nomCollab(h)
                      )}
                    </td>
                    <td>{libelleJour(h.jour_semaine)}</td>
                    <td className="mono">
                      {h.heure_debut.slice(0, 5)} – {h.heure_fin.slice(0, 5)}
                      {nuit ? (
                        <span className="badge badge--info" style={{ marginLeft: 8 }} title="La fin tombe le lendemain">
                          Nuit
                        </span>
                      ) : null}
                    </td>
                    <td className="small">
                      −{h.tolerance_avant_minutes} / +{h.tolerance_apres_minutes} min
                    </td>
                    <td className="small">
                      {h.date_debut || h.date_fin
                        ? `${h.date_debut ? formatDate(h.date_debut) : '…'} → ${h.date_fin ? formatDate(h.date_fin) : '…'}`
                        : 'Permanente'}
                    </td>
                    <td>
                      <span className={actif ? 'badge badge--success' : 'badge badge--default'}>
                        {actif ? 'Actif' : 'Inactif'}
                      </span>
                    </td>
                    {!lectureSeule ? (
                      <td>
                        <div className="page__head-actions">
                          <button
                            type="button"
                            className="btn btn--secondary btn--sm"
                            disabled={busyId === h.id}
                            onClick={() => ouvrirEdition(h)}
                          >
                            Modifier
                          </button>
                          {actif ? (
                            <button
                              type="button"
                              className="btn btn--danger btn--sm"
                              disabled={busyId === h.id}
                              onClick={() => void desactiver(h)}
                            >
                              Désactiver
                            </button>
                          ) : null}
                        </div>
                      </td>
                    ) : null}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      ) : null}

      {modalOuvert && !lectureSeule ? (
        <HoraireCollaborateurModal
          collaborateurs={collabs}
          edition={edition}
          onClose={() => setModalOuvert(false)}
          onSaved={async (estModification) => {
            setModalOuvert(false);
            setMsg(estModification ? 'Horaire spécifique mis à jour.' : 'Horaire spécifique enregistré.');
            await charger();
          }}
        />
      ) : null}
    </div>
  );
}

function HoraireCollaborateurModal({
  collaborateurs,
  edition,
  onClose,
  onSaved,
}: {
  collaborateurs: CollaborateurRow[];
  edition: HoraireCollaborateur | null;
  onClose: () => void;
  onSaved: (estModification: boolean) => Promise<void>;
}) {
  const [collaborateurId, setCollaborateurId] = useState(edition?.collaborateur_id ?? '');
  const [jourSemaine, setJourSemaine] = useState<JourSemaine>(edition?.jour_semaine ?? 'LUNDI');
  const [heureDebut, setHeureDebut] = useState(edition?.heure_debut.slice(0, 5) ?? '08:00');
  const [heureFin, setHeureFin] = useState(edition?.heure_fin.slice(0, 5) ?? '17:00');
  const [tolAvant, setTolAvant] = useState(edition?.tolerance_avant_minutes ?? 30);
  const [tolApres, setTolApres] = useState(edition?.tolerance_apres_minutes ?? 30);
  const [dateDebut, setDateDebut] = useState(edition?.date_debut ?? '');
  const [dateFin, setDateFin] = useState(edition?.date_fin ?? '');
  const [erreur, setErreur] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const nuit = estHoraireNuit(heureDebut, heureFin);

  function appliquerGardienNuit() {
    setHeureDebut(GARDIEN_NUIT_PRESET.heure_debut);
    setHeureFin(GARDIEN_NUIT_PRESET.heure_fin);
    setTolAvant(GARDIEN_NUIT_PRESET.tolerance_avant_minutes);
    setTolApres(GARDIEN_NUIT_PRESET.tolerance_apres_minutes);
    setErreur(null);
  }

  async function soumettre(e: FormEvent) {
    e.preventDefault();
    setErreur(null);
    if (!collaborateurId) {
      setErreur('Sélectionnez un collaborateur.');
      return;
    }
    if (!heureDebut || !heureFin) {
      setErreur('Renseignez les heures de début et de fin.');
      return;
    }
    if (heureDebut === heureFin) {
      setErreur('L’heure de début et l’heure de fin ne peuvent pas être identiques.');
      return;
    }
    if (dateDebut && dateFin && dateFin < dateDebut) {
      setErreur('La date de fin doit être postérieure ou égale à la date de début.');
      return;
    }

    const payload = {
      collaborateur_id: collaborateurId,
      jour_semaine: jourSemaine,
      heure_debut: heureDebut,
      heure_fin: heureFin,
      tolerance_avant_minutes: tolAvant,
      tolerance_apres_minutes: tolApres,
      date_debut: dateDebut || null,
      date_fin: dateFin || null,
    };

    setBusy(true);
    try {
      if (edition) {
        await putHoraireCollaborateur(edition.id, payload);
      } else {
        await postHoraireCollaborateur(payload);
      }
      await onSaved(Boolean(edition));
    } catch (er) {
      setErreur(messageErreurCode(er, 'Impossible d’enregistrer l’horaire spécifique.'));
      setBusy(false);
    }
  }

  return (
    <DialogPanel
      label={edition ? 'Modifier un horaire spécifique' : 'Ajouter un horaire spécifique'}
      onClose={() => { if (!busy) onClose(); }}
      style={{ width: 'min(640px, 94vw)', maxHeight: '88vh', overflow: 'auto' }}
    >
      <form onSubmit={(e) => void soumettre(e)}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, marginBottom: 12 }}>
          <h2 style={{ margin: 0 }}>
            {edition ? 'Modifier un horaire spécifique' : 'Ajouter un horaire spécifique'}
          </h2>
          <button type="button" className="btn btn--ghost btn--sm" disabled={busy} onClick={onClose}>
            Fermer
          </button>
        </div>

        <div style={{ marginBottom: 12 }}>
          <button
            type="button"
            className="btn btn--secondary btn--sm"
            disabled={busy}
            onClick={appliquerGardienNuit}
          >
            Gardien de nuit 22:00 – 06:00
          </button>
        </div>

        {erreur ? <ErrorAlert>{erreur}</ErrorAlert> : null}

        <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <FiltreCollaborateur
            id="hc-modal-collab"
            libelle="Collaborateur *"
            collaborateurs={collaborateurs}
            valeur={collaborateurId}
            disabled={busy || Boolean(edition)}
            onChange={setCollaborateurId}
          />

          <div>
            <label className="field-label" htmlFor="hc-modal-jour">Jour de la semaine *</label>
            <select
              id="hc-modal-jour"
              className="field-input"
              disabled={busy}
              value={jourSemaine}
              onChange={(e) => setJourSemaine(e.target.value as JourSemaine)}
            >
              {JOURS_SEMAINE.map((j) => (
                <option key={j.value} value={j.value}>{j.label}</option>
              ))}
            </select>
          </div>

          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10 }}>
            <div>
              <label className="field-label">Heure de début *</label>
              <SaisieHeure
                valeur={heureDebut}
                disabled={busy}
                ariaLabel="Heure de début"
                onChange={setHeureDebut}
              />
            </div>
            <div>
              <label className="field-label">Heure de fin *</label>
              <SaisieHeure
                valeur={heureFin}
                disabled={busy}
                ariaLabel="Heure de fin"
                onChange={setHeureFin}
              />
            </div>
          </div>

          {nuit ? (
            <div>
              <span className="badge badge--info">Nuit · fin le lendemain</span>
            </div>
          ) : null}

          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10 }}>
            <div>
              <label className="field-label" htmlFor="hc-modal-tol-avant">Tolérance avant (min)</label>
              <select
                id="hc-modal-tol-avant"
                className="field-input"
                disabled={busy}
                value={tolAvant}
                onChange={(e) => setTolAvant(Number(e.target.value))}
              >
                {TOLERANCES_MINUTES.map((m) => (
                  <option key={m} value={m}>{m}</option>
                ))}
              </select>
            </div>
            <div>
              <label className="field-label" htmlFor="hc-modal-tol-apres">Tolérance après (min)</label>
              <select
                id="hc-modal-tol-apres"
                className="field-input"
                disabled={busy}
                value={tolApres}
                onChange={(e) => setTolApres(Number(e.target.value))}
              >
                {TOLERANCES_MINUTES.map((m) => (
                  <option key={m} value={m}>{m}</option>
                ))}
              </select>
            </div>
          </div>

          <div style={{ display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10 }}>
            <ChampDate
              id="hc-modal-date-debut"
              libelle="Date de début (optionnel)"
              valeur={dateDebut}
              max={dateFin || undefined}
              onChange={setDateDebut}
            />
            <ChampDate
              id="hc-modal-date-fin"
              libelle="Date de fin (optionnel)"
              valeur={dateFin}
              min={dateDebut || undefined}
              onChange={setDateFin}
            />
          </div>

          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
            <button type="button" className="btn btn--ghost" disabled={busy} onClick={onClose}>
              Annuler
            </button>
            <button type="submit" className="btn btn--primary" disabled={busy}>
              {busy ? 'Enregistrement…' : edition ? 'Mettre à jour' : 'Enregistrer'}
            </button>
          </div>
        </div>
      </form>
    </DialogPanel>
  );
}
