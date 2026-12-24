import { FormEvent, useState } from 'react';
import type { UrgenceHeuresSupRequest } from '../api/heuresSupApi';
import type { PresenceSite } from '../api/presenceApi';
import type { CollaborateurRow } from '../api/rhClient';
import SelecteurCollaborateursMulti from './SelecteurCollaborateursMulti';
import { ErrorAlert } from './ui';
import { DialogPanel } from './useDialogA11y';

export const MOTIF_URGENCE_MIN = 10;
export const COLLABS_URGENCE_MAX = 50;

/** Formate un Date local en valeur `YYYY-MM-DDTHH:mm` pour `<input type="datetime-local">`. */
function dateVersInputLocal(d: Date): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`;
}

/** Convertit une valeur `datetime-local` en ISO UTC (`...Z`), ou `null` si invalide. */
export function inputLocalVersIsoUtc(valeur: string): string | null {
  if (!valeur || !valeur.trim()) return null;
  const d = new Date(valeur);
  if (Number.isNaN(d.getTime())) return null;
  return d.toISOString();
}

export function validerUrgenceHeuresSup(params: {
  siteId: string;
  collaborateurIds: string[];
  debutLocal: string;
  finLocal: string;
  motif: string;
}): { erreur: string | null; debutIso: string | null; finIso: string | null } {
  if (!params.siteId) {
    return { erreur: 'Sélectionnez un site.', debutIso: null, finIso: null };
  }
  if (params.collaborateurIds.length === 0 || params.collaborateurIds.length > COLLABS_URGENCE_MAX) {
    return {
      erreur: `Sélectionnez entre 1 et ${COLLABS_URGENCE_MAX} collaborateurs.`,
      debutIso: null,
      finIso: null,
    };
  }
  const debutIso = inputLocalVersIsoUtc(params.debutLocal);
  const finIso = inputLocalVersIsoUtc(params.finLocal);
  if (!debutIso || !finIso) {
    return { erreur: 'Renseignez les dates et heures de début et de fin.', debutIso: null, finIso: null };
  }
  if (Date.parse(finIso) <= Date.parse(debutIso)) {
    return {
      erreur: 'La fin de la plage doit être postérieure au début.',
      debutIso: null,
      finIso: null,
    };
  }
  const motifTrim = params.motif.trim();
  if (motifTrim.length < MOTIF_URGENCE_MIN) {
    return {
      erreur: `Le motif doit contenir au moins ${MOTIF_URGENCE_MIN} caractères.`,
      debutIso: null,
      finIso: null,
    };
  }
  return { erreur: null, debutIso, finIso };
}

type Props = {
  sites: Pick<PresenceSite, 'id' | 'libelle'>[];
  collaborateurs: CollaborateurRow[];
  onClose: () => void;
  onSubmit: (payload: UrgenceHeuresSupRequest) => Promise<void>;
  /** Message d'aide contextuel (optionnel). */
  description?: string;
};

/**
 * Modale d'ouverture d'une urgence d'heures supplémentaires (D-P40).
 * Réutilisée par la Plateforme RH (`HeuresSupPage`) et l'Espace Équipe (`EquipePointagesPage`).
 */
export default function UrgenceHeuresSupModal({
  sites,
  collaborateurs,
  onClose,
  onSubmit,
  description = 'Ouvre immédiatement une plage horaire exceptionnelle de pointage pour les collaborateurs sélectionnés.',
}: Props) {
  const maintenant = new Date();
  const plusDeuxHeures = new Date(maintenant.getTime() + 2 * 60 * 60 * 1000);

  const [siteId, setSiteId] = useState(sites[0]?.id ?? '');
  const [selection, setSelection] = useState<string[]>([]);
  const [debutLocal, setDebutLocal] = useState(() => dateVersInputLocal(maintenant));
  const [finLocal, setFinLocal] = useState(() => dateVersInputLocal(plusDeuxHeures));
  const [motif, setMotif] = useState('');
  const [erreur, setErreur] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function soumettre(e: FormEvent) {
    e.preventDefault();
    setErreur(null);
    const v = validerUrgenceHeuresSup({
      siteId,
      collaborateurIds: selection,
      debutLocal,
      finLocal,
      motif,
    });
    if (v.erreur || !v.debutIso || !v.finIso) {
      setErreur(v.erreur ?? 'Formulaire invalide.');
      return;
    }
    setBusy(true);
    try {
      await onSubmit({
        site_id: siteId,
        collaborateur_ids: selection,
        plage_debut_ts: v.debutIso,
        plage_fin_ts: v.finIso,
        motif: motif.trim(),
      });
    } catch (err) {
      setErreur(err instanceof Error && err.message ? err.message : 'Impossible d’ouvrir l’urgence d’heures supplémentaires.');
      setBusy(false);
    }
  }

  return (
    <DialogPanel
      label="Ouvrir une urgence d’heures supplémentaires"
      onClose={() => { if (!busy) onClose(); }}
      style={{ width: 'min(680px, 94vw)', maxHeight: '88vh', overflow: 'auto' }}
    >
      <form onSubmit={(e) => void soumettre(e)}>
        <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, marginBottom: 10 }}>
          <h2 style={{ margin: 0 }}>Ouvrir une urgence HS</h2>
          <button type="button" className="btn btn--ghost btn--sm" disabled={busy} onClick={onClose}>
            Fermer
          </button>
        </div>
        <p className="muted small" style={{ marginTop: 0 }}>{description}</p>
        {erreur ? <ErrorAlert>{erreur}</ErrorAlert> : null}

        <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <div>
            <label className="field-label" htmlFor="urg-hs-site">Site *</label>
            <select
              id="urg-hs-site"
              className="field-input"
              disabled={busy}
              value={siteId}
              onChange={(e) => setSiteId(e.target.value)}
            >
              <option value="">Sélectionner un site…</option>
              {sites.map((s) => (
                <option key={s.id} value={s.id}>{s.libelle}</option>
              ))}
            </select>
          </div>

          <SelecteurCollaborateursMulti
            id="urg-hs-collabs"
            libelle={`Collaborateurs (1 à ${COLLABS_URGENCE_MAX}) *`}
            collaborateurs={collaborateurs}
            valeurs={selection}
            disabled={busy}
            maxSelection={COLLABS_URGENCE_MAX}
            onChange={setSelection}
          />

          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(220px, 1fr))', gap: 10 }}>
            <div>
              <label className="field-label" htmlFor="urg-hs-debut">Début de la plage *</label>
              <input
                id="urg-hs-debut"
                type="datetime-local"
                className="field-input"
                required
                disabled={busy}
                value={debutLocal}
                onChange={(e) => setDebutLocal(e.target.value)}
              />
            </div>
            <div>
              <label className="field-label" htmlFor="urg-hs-fin">Fin de la plage *</label>
              <input
                id="urg-hs-fin"
                type="datetime-local"
                className="field-input"
                required
                disabled={busy}
                value={finLocal}
                onChange={(e) => setFinLocal(e.target.value)}
              />
            </div>
          </div>

          <div>
            <label className="field-label" htmlFor="urg-hs-motif">
              Motif (min. {MOTIF_URGENCE_MIN} caractères) *
            </label>
            <textarea
              id="urg-hs-motif"
              className="field-input field-input--area"
              rows={3}
              maxLength={500}
              required
              disabled={busy}
              value={motif}
              onChange={(e) => setMotif(e.target.value)}
              placeholder="Décrivez la situation d’urgence justifiant l’ouverture immédiate…"
            />
            <div className="muted small" style={{ marginTop: 2 }}>
              {motif.trim().length} / {MOTIF_URGENCE_MIN} caractères minimum
            </div>
          </div>

          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 8 }}>
            <button type="button" className="btn btn--ghost" disabled={busy} onClick={onClose}>
              Annuler
            </button>
            <button type="submit" className="btn btn--danger" disabled={busy}>
              {busy ? 'Ouverture…' : 'Ouvrir l’urgence HS'}
            </button>
          </div>
        </div>
      </form>
    </DialogPanel>
  );
}
