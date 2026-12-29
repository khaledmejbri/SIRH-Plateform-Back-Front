import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  activerModeleWorkflow,
  creerModeleWorkflow,
  desactiverModeleWorkflow,
  estConflitWorkflow,
  estTypeReglesMetier,
  executerPourConfirmation,
  exporterPackReglesWorkflowBrut,
  getActivationsWorkflow,
  getCatalogueWorkflow,
  getModelesWorkflow,
  importerPackReglesWorkflow,
  messageErreurWorkflow,
  putActivationWorkflow,
  supprimerModeleWorkflow,
  type ActivationWorkflow,
  type CatalogueWorkflow,
  type ImportPackResponse,
  type ModeActivation,
  type ModeleResume,
  type PackReglesDto,
} from '../../api/workflowApi';
import { useLectureSeule } from '../../auth/useLectureSeule';
import { useConfirm } from '../../components/ConfirmDialog';
import { EmptyState, ErrorAlert, LoadingState, PageHeader } from '../../components/ui';
import { formatDateHeure } from '../../utils/format';
import { libelleSousTypeModele } from '../../workflow/valeursListes';

type OngletStudio = 'tous' | 'regles' | 'circuits';

type Props = {
  initialCatalogue?: CatalogueWorkflow | null;
  initialActivations?: ActivationWorkflow[];
  initialModeles?: ModeleResume[];
  initialFormOuvert?: boolean;
  initialObjetType?: string;
  initialOnglet?: OngletStudio;
  initialPackAImporter?: PackReglesDto | null;
  initialRapportImport?: ImportPackResponse | null;
};

/** Nom de fichier normalisé pour l'export JSON d'un pack de règles. */
export function nomFichierExportPack(date: Date = new Date()): string {
  const annee = date.getFullYear();
  const mois = String(date.getMonth() + 1).padStart(2, '0');
  const jour = String(date.getDate()).padStart(2, '0');
  return `pack-regles-sirh-${annee}-${mois}-${jour}.json`;
}

/** Vérifie la structure minimale d'un fichier JSON avant de proposer la confirmation d'import. */
export function estPackReglesValide(raw: unknown): raw is PackReglesDto {
  if (!raw || typeof raw !== 'object') return false;
  const obj = raw as Record<string, unknown>;
  return (
    typeof obj.format_pack === 'number' &&
    typeof obj.exporte_le === 'string' &&
    typeof obj.nb_modeles === 'number' &&
    typeof obj.sha256 === 'string' &&
    Array.isArray(obj.modeles)
  );
}

function libelleStatutImportPack(action: string): { texte: string; ton: 'success' | 'info' | 'neutral' } {
  if (action === 'CREE') return { texte: 'Créé', ton: 'success' };
  if (action === 'NOUVEAU_BROUILLON') return { texte: 'Nouveau brouillon', ton: 'info' };
  if (action === 'BROUILLON_MIS_A_JOUR') return { texte: 'Brouillon mis à jour', ton: 'info' };
  return { texte: action, ton: 'neutral' };
}

/** Message de confirmation adapté selon le type d'objet (POINTAGE, TEMPS_TRAVAIL ou circuit de demandes). */
export function messageConfirmationBasculeMode(objetType: string, cible: ModeActivation): string {
  if (objetType === 'POINTAGE') {
    return cible === 'MOTEUR'
      ? 'Les règles de pointage et de notifications suivront la version publiée du modèle Pointage actif.'
      : 'Les règles de pointage et de notifications configurées dans le moteur seront désactivées (retour au circuit standard).';
  }
  if (objetType === 'TEMPS_TRAVAIL') {
    return cible === 'MOTEUR'
      ? 'Les calculs de temps de travail et exports Excel suivront les règles dynamiques publiées de ce modèle.'
      : 'Les règles dynamiques seront désactivées (retour au calcul et à l’export standards).';
  }
  return cible === 'MOTEUR'
    ? 'Les nouvelles demandes de ce type suivront le modèle publié actif. Les demandes déjà en cours gardent leur circuit.'
    : 'Les nouvelles demandes de ce type reviendront au circuit standard. Les instances déjà démarrées dans le moteur continuent jusqu’à leur terme.';
}

function metaDomaineRegles(objetType: string): {
  description: string;
  codeDefaut: string;
  libelleDefaut: string;
  accentBg: string;
  accentFg: string;
  accentBorder: string;
  icone: 'temps' | 'pointage' | 'generique';
} {
  if (objetType === 'TEMPS_TRAVAIL') {
    return {
      description:
        'Pilotez les jours fériés, les seuils de calcul, les plafonds, les heures supplémentaires et la mise en forme de l’export Excel par régime ou par unité.',
      codeDefaut: 'REGLES_TEMPS_TRAVAIL',
      libelleDefaut: 'Politique Temps de travail & Export',
      accentBg: '#eff6ff',
      accentFg: '#1d4ed8',
      accentBorder: '#bfdbfe',
      icone: 'temps',
    };
  }
  if (objetType === 'POINTAGE') {
    return {
      description:
        'Configurez les pauses, le calcul de journée, les tolérances de retard et les notifications dynamiques de pointage par site, type de lieu ou régime.',
      codeDefaut: 'REGLES_POINTAGE',
      libelleDefaut: 'Politique Pointage & Notifications',
      accentBg: '#f0fdfa',
      accentFg: '#0f766e',
      accentBorder: '#99f6e4',
      icone: 'pointage',
    };
  }
  if (objetType === 'REGLES_DOCUMENTS') {
    return {
      description:
        'Définissez la file d’attente (FIFO / libre), la détection de doublons, le délai de carence et les délais cibles (SLA) pour les demandes de documents.',
      codeDefaut: 'REGLES_DOCUMENTS',
      libelleDefaut: 'Politique Documents RH',
      accentBg: '#eef2ff',
      accentFg: '#4338ca',
      accentBorder: '#c7d2fe',
      icone: 'generique',
    };
  }
  if (objetType === 'REGLES_CONGES') {
    return {
      description:
        'Pilotez le préavis minimum, les demandes rétroactives, les justificatifs obligatoires, la durée maximale et le découvert autorisé des congés.',
      codeDefaut: 'REGLES_CONGES',
      libelleDefaut: 'Politique Congés & Soldes',
      accentBg: '#ecfdf5',
      accentFg: '#047857',
      accentBorder: '#a7f3d0',
      icone: 'generique',
    };
  }
  if (objetType === 'REGLES_FORMATIONS') {
    return {
      description:
        'Encadrez l’ancienneté minimale, les plafonds de coût, le quota annuel, le délai de carence et la justification obligatoire des formations.',
      codeDefaut: 'REGLES_FORMATIONS',
      libelleDefaut: 'Politique Formations',
      accentBg: '#fffbeb',
      accentFg: '#b45309',
      accentBorder: '#fde68a',
      icone: 'generique',
    };
  }
  if (objetType === 'REGLES_EVALUATIONS') {
    return {
      description:
        'Configurez l’éligibilité aux campagnes d’évaluation, les seuils d’alerte d’écart orange / rouge et le déclenchement des alertes urgentes.',
      codeDefaut: 'REGLES_EVALUATIONS',
      libelleDefaut: 'Politique Évaluations',
      accentBg: '#fdf2f8',
      accentFg: '#be185d',
      accentBorder: '#fbcfe8',
      icone: 'generique',
    };
  }
  return {
    description:
      'Définissez des règles conditionnelles (SI … ALORS … SINON …) appliquées automatiquement par le moteur de règles métier.',
    codeDefaut: `REGLES_${objetType}`.slice(0, 40),
    libelleDefaut: 'Politique de règles métier',
    accentBg: '#f1f5f9',
    accentFg: '#334155',
    accentBorder: '#cbd5e1',
    icone: 'generique',
  };
}

function IconeDomaine({ type }: { type: 'temps' | 'pointage' | 'generique' }) {
  if (type === 'temps') {
    return (
      <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
        <circle cx="12" cy="12" r="9" />
        <path d="M12 7v5l3 2" />
      </svg>
    );
  }
  if (type === 'pointage') {
    return (
      <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
        <path d="M12 22s7-5.5 7-12a7 7 0 1 0-14 0c0 6.5 7 12 7 12z" />
        <circle cx="12" cy="10" r="2.5" />
      </svg>
    );
  }
  return (
    <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
      <path d="M4 6h16M4 12h10M4 18h14" />
    </svg>
  );
}

export default function WorkflowsListePage({
  initialCatalogue = null,
  initialActivations = [],
  initialModeles = [],
  initialFormOuvert = false,
  initialObjetType = 'CONGE',
  initialOnglet = 'tous',
  initialPackAImporter = null,
  initialRapportImport = null,
}: Props = {}) {
  const lectureSeule = useLectureSeule();
  const confirm = useConfirm();
  const navigate = useNavigate();
  const inputFichierPackRef = useRef<HTMLInputElement | null>(null);

  const [catalogue, setCatalogue] = useState<CatalogueWorkflow | null>(initialCatalogue);
  const [activations, setActivations] = useState<ActivationWorkflow[]>(initialActivations);
  const [modeles, setModeles] = useState<ModeleResume[]>(initialModeles);
  const [chargement, setChargement] = useState(!(initialCatalogue && initialActivations.length > 0));
  const [erreur, setErreur] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);

  const [onglet, setOnglet] = useState<OngletStudio>(initialOnglet);
  const [filtreType, setFiltreType] = useState('');
  const [creationRapideEnCours, setCreationRapideEnCours] = useState<string | null>(null);

  const [formOuvert, setFormOuvert] = useState(initialFormOuvert);
  const [code, setCode] = useState('');
  const [libelle, setLibelle] = useState('');
  const [description, setDescription] = useState('');
  const [objetType, setObjetType] = useState(initialObjetType);
  const [sousType, setSousType] = useState('');
  const [envoiCreation, setEnvoiCreation] = useState(false);
  const [erreurCreation, setErreurCreation] = useState<string | null>(null);

  // Import / Export de packs de règles JSON signés (Lot R3)
  const [exportEnCours, setExportEnCours] = useState(false);
  const [packAImporter, setPackAImporter] = useState<PackReglesDto | null>(initialPackAImporter);
  const [importEnCours, setImportEnCours] = useState(false);
  const [rapportImport, setRapportImport] = useState<ImportPackResponse | null>(initialRapportImport);
  const [erreurPack, setErreurPack] = useState<string | null>(null);

  const charger = useCallback(async () => {
    setChargement(true);
    setErreur(null);
    try {
      const [cat, acts, page] = await Promise.all([
        getCatalogueWorkflow(),
        getActivationsWorkflow(),
        getModelesWorkflow({ page: 0, taille: 200 }),
      ]);
      setCatalogue(cat);
      setActivations(acts);
      setModeles(page.elements ?? []);
    } catch (e) {
      setErreur(messageErreurWorkflow(e));
    } finally {
      setChargement(false);
    }
  }, []);

  useEffect(() => {
    void charger();
  }, [charger]);

  const modelesParType = useMemo(() => {
    const m = new Map<string, ModeleResume[]>();
    for (const mod of modeles) {
      const arr = m.get(mod.objet_type) ?? [];
      arr.push(mod);
      m.set(mod.objet_type, arr);
    }
    return m;
  }, [modeles]);

  const domainesRegles = useMemo(
    () => activations.filter((a) => estTypeReglesMetier(a.objet_type, catalogue)),
    [activations, catalogue],
  );

  const circuitsValidation = useMemo(
    () => activations.filter((a) => !estTypeReglesMetier(a.objet_type, catalogue)),
    [activations, catalogue],
  );

  const circuitsFiltres = useMemo(() => {
    if (!filtreType) return circuitsValidation;
    return circuitsValidation.filter((a) => a.objet_type === filtreType);
  }, [circuitsValidation, filtreType]);

  const estTypeCreationRegles = estTypeReglesMetier(objetType, catalogue);

  const libellesDomaines = useMemo(() => {
    const map = new Map<string, string>();
    for (const t of catalogue?.types ?? []) map.set(t.objet_type, t.libelle);
    for (const a of activations) {
      if (!map.has(a.objet_type)) map.set(a.objet_type, a.libelle);
    }
    return map;
  }, [catalogue, activations]);

  const domainesPackAImporter = useMemo(() => {
    if (!packAImporter) return [];
    const vus = new Set<string>();
    const resultat: string[] = [];
    for (const m of packAImporter.modeles) {
      if (!m?.objet_type || vus.has(m.objet_type)) continue;
      vus.add(m.objet_type);
      resultat.push(libellesDomaines.get(m.objet_type) ?? m.objet_type);
    }
    return resultat;
  }, [packAImporter, libellesDomaines]);

  async function exporterPack() {
    setExportEnCours(true);
    setErreurPack(null);
    try {
      const jsonBrut = await exporterPackReglesWorkflowBrut();
      let nbModeles: number | null = null;
      try {
        const apercu = JSON.parse(jsonBrut) as Partial<PackReglesDto>;
        if (typeof apercu?.nb_modeles === 'number') nbModeles = apercu.nb_modeles;
      } catch {
        // Téléchargement brut conservé tel quel même si le parse d'aperçu échoue.
      }
      const blob = new Blob([jsonBrut], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const lien = document.createElement('a');
      lien.href = url;
      lien.download = nomFichierExportPack();
      document.body.appendChild(lien);
      lien.click();
      lien.remove();
      URL.revokeObjectURL(url);
      setMessage(
        nbModeles !== null
          ? `Pack de règles exporté (${nbModeles} modèle(s)).`
          : 'Pack de règles exporté.',
      );
    } catch (e) {
      setErreurPack(messageErreurWorkflow(e));
    } finally {
      setExportEnCours(false);
    }
  }

  async function lireFichierPack(e: React.ChangeEvent<HTMLInputElement>) {
    const fichier = e.target.files?.[0];
    e.target.value = '';
    if (!fichier || lectureSeule) return;
    setErreurPack(null);
    setRapportImport(null);
    try {
      const texte = await fichier.text();
      let json: unknown;
      try {
        json = JSON.parse(texte);
      } catch {
        setPackAImporter(null);
        setErreurPack('Le fichier sélectionné n’est pas un JSON valide.');
        return;
      }
      if (!estPackReglesValide(json)) {
        setPackAImporter(null);
        setErreurPack('Le fichier JSON ne correspond pas à un pack de règles SIRH valide.');
        return;
      }
      setPackAImporter(json);
    } catch {
      setPackAImporter(null);
      setErreurPack('Impossible de lire le fichier sélectionné.');
    }
  }

  async function confirmerImportPack() {
    if (!packAImporter || lectureSeule) return;
    setImportEnCours(true);
    setErreurPack(null);
    try {
      const rapport = await importerPackReglesWorkflow(packAImporter);
      setRapportImport(rapport);
      setPackAImporter(null);
      setMessage(
        `Import terminé : ${rapport.importes} modèle(s) traité(s) (${rapport.crees} créé(s), ${rapport.brouillons_mis_a_jour} brouillon(s) mis à jour).`,
      );
      await charger();
    } catch (e) {
      setErreurPack(messageErreurWorkflow(e));
    } finally {
      setImportEnCours(false);
    }
  }

  async function basculerMode(a: ActivationWorkflow) {
    if (lectureSeule) return;
    const cible: ModeActivation = a.mode === 'MOTEUR' ? 'HERITE' : 'MOTEUR';
    const libCible = cible === 'MOTEUR' ? 'Circuit paramétré' : 'Circuit standard';
    let conflit = false;
    const ok = await confirm({
      title: `Basculer « ${a.libelle} » vers ${libCible} ?`,
      message: messageConfirmationBasculeMode(a.objet_type, cible),
      confirmLabel: `Passer en ${libCible}`,
      envoyer: () => executerPourConfirmation(() => putActivationWorkflow(a.objet_type, cible, a.version)),
      echecDefinitif: (e) => {
        conflit = estConflitWorkflow(e);
        return conflit;
      },
    });
    if (ok) {
      setMessage(`« ${a.libelle} » basculé en ${libCible}.`);
      await charger();
    } else if (conflit) {
      await charger();
      setErreur('Ce réglage a été modifié entre-temps par un autre utilisateur : la liste a été rechargée.');
    }
  }

  async function creerPolitiqueRapide(a: ActivationWorkflow) {
    if (lectureSeule) return;
    const meta = metaDomaineRegles(a.objet_type);
    const codesExistants = new Set(modeles.map((m) => m.code.toUpperCase()));
    let codeUnique = meta.codeDefaut;
    if (codesExistants.has(codeUnique)) {
      let n = 2;
      while (codesExistants.has(`${meta.codeDefaut}_${n}`.slice(0, 40))) n += 1;
      codeUnique = `${meta.codeDefaut}_${n}`.slice(0, 40);
    }

    setCreationRapideEnCours(a.objet_type);
    setErreur(null);
    try {
      const cree = await creerModeleWorkflow({
        code: codeUnique,
        libelle: meta.libelleDefaut,
        description: meta.description,
        objet_type: a.objet_type,
        sous_type: null,
      });
      navigate(`/app/parametres/workflows/${cree.id}`);
    } catch (err) {
      setErreur(messageErreurWorkflow(err));
    } finally {
      setCreationRapideEnCours(null);
    }
  }

  async function soumettreCreation(e: React.FormEvent) {
    e.preventDefault();
    if (lectureSeule) return;
    const c = code.trim().toUpperCase();
    const l = libelle.trim();
    if (!/^[A-Z0-9_]{2,40}$/.test(c)) {
      setErreurCreation('Le code doit contenir 2 à 40 caractères (majuscules, chiffres ou _).');
      return;
    }
    if (l.length < 2 || l.length > 80) {
      setErreurCreation('Le libellé doit contenir entre 2 et 80 caractères.');
      return;
    }
    setEnvoiCreation(true);
    setErreurCreation(null);
    try {
      const cree = await creerModeleWorkflow({
        code: c,
        libelle: l,
        description: description.trim() || null,
        objet_type: objetType,
        sous_type: estTypeCreationRegles
          ? null
          : sousType.trim()
            ? sousType.trim().toUpperCase()
            : null,
      });
      setFormOuvert(false);
      setCode('');
      setLibelle('');
      setDescription('');
      setSousType('');
      navigate(`/app/parametres/workflows/${cree.id}`);
    } catch (err) {
      setErreurCreation(messageErreurWorkflow(err));
    } finally {
      setEnvoiCreation(false);
    }
  }

  async function basculerActif(m: ModeleResume) {
    if (lectureSeule) return;
    let conflit = false;
    const ok = await confirm({
      title: m.actif ? `Désactiver « ${m.libelle} » ?` : `Activer « ${m.libelle} » ?`,
      message: m.actif
        ? 'Ce modèle ne sera plus sélectionné pour les nouvelles demandes.'
        : 'Ce modèle pourra être utilisé pour les nouvelles demandes de son type.',
      confirmLabel: m.actif ? 'Désactiver' : 'Activer',
      danger: m.actif,
      envoyer: () =>
        executerPourConfirmation(() =>
          m.actif ? desactiverModeleWorkflow(m.id, m.version) : activerModeleWorkflow(m.id, m.version),
        ),
      echecDefinitif: (e) => {
        conflit = estConflitWorkflow(e);
        return conflit;
      },
    });
    if (ok) {
      setMessage(m.actif ? 'Modèle désactivé.' : 'Modèle activé.');
      await charger();
    } else if (conflit) {
      await charger();
      setErreur('Ce modèle a été modifié entre-temps par un autre utilisateur : la liste a été rechargée.');
    }
  }

  async function supprimer(m: ModeleResume) {
    if (lectureSeule) return;
    let conflit = false;
    const ok = await confirm({
      title: `Supprimer « ${m.libelle} » ?`,
      message: 'Ce modèle jamais publié et ses brouillons seront supprimés définitivement.',
      confirmLabel: 'Supprimer',
      danger: true,
      envoyer: () => executerPourConfirmation(() => supprimerModeleWorkflow(m.id)),
      echecDefinitif: (e) => {
        conflit = estConflitWorkflow(e);
        return conflit;
      },
    });
    if (ok) {
      setMessage('Modèle supprimé.');
      await charger();
    } else if (conflit) {
      await charger();
      setErreur('Ce modèle a changé entre-temps : la liste a été rechargée.');
    }
  }

  const afficherRegles = onglet === 'tous' || onglet === 'regles';
  const afficherCircuits = onglet === 'tous' || onglet === 'circuits';

  return (
    <div className="page">
      <PageHeader
        title="Studio des règles & workflows"
        lead="Pilotez vos règles métier dynamiques et vos circuits d’approbation depuis un espace unifié, sans code."
        actions={
          !lectureSeule ? (
            <button type="button" className="btn btn--primary" onClick={() => setFormOuvert((v) => !v)}>
              {formOuvert ? 'Fermer' : 'Nouveau modèle'}
            </button>
          ) : null
        }
      />

      {message ? <div className="alert alert--success" role="status" style={{ marginBottom: 12 }}>{message}</div> : null}
      {erreur ? (
        <ErrorAlert>
          {erreur}{' '}
          <button type="button" className="btn btn--secondary btn--sm" onClick={() => void charger()}>
            Réessayer
          </button>
        </ErrorAlert>
      ) : null}

      {formOuvert && !lectureSeule ? (
        <form className="card" style={{ marginBottom: 16 }} onSubmit={(e) => void soumettreCreation(e)}>
          <h3 style={{ marginBottom: 12 }}>Créer un modèle de workflow</h3>
          {erreurCreation ? <ErrorAlert>{erreurCreation}</ErrorAlert> : null}
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(210px, 1fr))', gap: 12, marginTop: 8 }}>
            <div>
              <label className="field-label" htmlFor="wf-new-code">Code</label>
              <input
                id="wf-new-code"
                className="field-input"
                placeholder="EX_CONGE_LONG"
                maxLength={40}
                required
                value={code}
                onChange={(e) => setCode(e.target.value.toUpperCase())}
              />
            </div>
            <div>
              <label className="field-label" htmlFor="wf-new-lib">Libellé</label>
              <input
                id="wf-new-lib"
                className="field-input"
                placeholder="Congé long"
                maxLength={80}
                required
                value={libelle}
                onChange={(e) => setLibelle(e.target.value)}
              />
            </div>
            <div>
              <label className="field-label" htmlFor="wf-new-type">Type d’objet</label>
              <select
                id="wf-new-type"
                className="field-input"
                value={objetType}
                onChange={(e) => {
                  const next = e.target.value;
                  setObjetType(next);
                  if (estTypeReglesMetier(next, catalogue)) setSousType('');
                }}
              >
                {(catalogue?.types ?? []).map((t) => (
                  <option key={t.objet_type} value={t.objet_type}>{t.libelle}</option>
                ))}
              </select>
            </div>
            {!estTypeCreationRegles ? (
              <div>
                <label className="field-label" htmlFor="wf-new-sous">Sous-type (facultatif)</label>
                <input
                  id="wf-new-sous"
                  className="field-input"
                  placeholder="ex. ANNUEL (vide = tous)"
                  maxLength={40}
                  value={sousType}
                  onChange={(e) => setSousType(e.target.value.toUpperCase())}
                />
              </div>
            ) : null}
          </div>
          <div style={{ marginTop: 10 }}>
            <label className="field-label" htmlFor="wf-new-desc">Description (facultatif)</label>
            <input
              id="wf-new-desc"
              className="field-input"
              maxLength={300}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
            />
          </div>
          <div style={{ display: 'flex', gap: 8, marginTop: 12 }}>
            <button type="submit" className="btn btn--primary" disabled={envoiCreation}>
              {envoiCreation ? 'Création…' : 'Créer et ouvrir l’éditeur'}
            </button>
            <button type="button" className="btn btn--ghost" onClick={() => setFormOuvert(false)}>
              Annuler
            </button>
          </div>
        </form>
      ) : null}

      {/* Barre d'onglets du Studio avec compteurs */}
      <div className="tabs" role="tablist" aria-label="Catégories de workflows et règles" style={{ marginBottom: 18 }}>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'regles'}
          className={`tab${onglet === 'regles' ? ' tab--active' : ''}`}
          onClick={() => setOnglet('regles')}
        >
          Moteur de règles métier ({domainesRegles.length})
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'circuits'}
          className={`tab${onglet === 'circuits' ? ' tab--active' : ''}`}
          onClick={() => setOnglet('circuits')}
        >
          Circuits d’approbation ({circuitsValidation.length})
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={onglet === 'tous'}
          className={`tab${onglet === 'tous' ? ' tab--active' : ''}`}
          onClick={() => setOnglet('tous')}
        >
          Tous ({activations.length})
        </button>
      </div>

      {chargement ? <LoadingState /> : null}
      {!chargement && activations.length === 0 ? (
        <EmptyState title="Aucun type de workflow disponible">
          Vérifiez que le service de workflow est démarré.
        </EmptyState>
      ) : null}

      {/* Univers 1 : Moteur de règles métier */}
      {!chargement && afficherRegles && (domainesRegles.length > 0 || onglet === 'regles') ? (
        <section aria-label="Moteur de règles métier" style={{ marginBottom: 24 }}>
          <div
            style={{
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'flex-end',
              flexWrap: 'wrap',
              gap: 12,
              marginBottom: 12,
            }}
          >
            <div>
              <h2 style={{ margin: '0 0 2px 0', fontSize: '1.12rem' }}>Moteur de règles métier</h2>
              <p className="small muted" style={{ margin: 0 }}>
                Règles conditionnelles dynamiques appliquées au calcul du temps de travail, aux exports Excel, au pointage, aux documents, congés, formations et évaluations.
              </p>
            </div>
            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', alignItems: 'center' }}>
              <button
                type="button"
                id="btn-exporter-pack-regles"
                className="btn btn--secondary btn--sm"
                disabled={exportEnCours}
                onClick={() => void exporterPack()}
              >
                {exportEnCours ? 'Export…' : 'Exporter le pack (.json)'}
              </button>
              {!lectureSeule ? (
                <>
                  <input
                    ref={inputFichierPackRef}
                    id="input-importer-pack-regles"
                    type="file"
                    accept=".json,application/json"
                    style={{ display: 'none' }}
                    onChange={(e) => void lireFichierPack(e)}
                  />
                  <button
                    type="button"
                    id="btn-importer-pack-regles"
                    className="btn btn--secondary btn--sm"
                    disabled={importEnCours}
                    onClick={() => inputFichierPackRef.current?.click()}
                  >
                    Importer un pack (.json)
                  </button>
                </>
              ) : null}
            </div>
          </div>

          {erreurPack ? (
            <ErrorAlert>
              {erreurPack}
            </ErrorAlert>
          ) : null}

          {packAImporter && !lectureSeule ? (
            <div
              className="card"
              role="region"
              aria-label="Confirmation d’import du pack de règles"
              style={{
                marginBottom: 14,
                borderLeft: '4px solid #2563eb',
                background: '#f8fafc',
                display: 'flex',
                flexDirection: 'column',
                gap: 10,
              }}
            >
              <h3 style={{ margin: 0, fontSize: '1rem' }}>Confirmer l’import du pack de règles</h3>
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(190px, 1fr))', gap: 8 }} className="small">
                <div>
                  <span className="muted">Modèles inclus : </span>
                  <strong>{packAImporter.nb_modeles}</strong>
                </div>
                <div>
                  <span className="muted">Date d’export : </span>
                  <strong>{formatDateHeure(packAImporter.exporte_le)}</strong>
                </div>
                <div>
                  <span className="muted">Empreinte SHA-256 : </span>
                  <code>{packAImporter.sha256.slice(0, 12)}…</code>
                </div>
              </div>
              {domainesPackAImporter.length > 0 ? (
                <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6, alignItems: 'center' }}>
                  <span className="small muted">Domaines inclus :</span>
                  {domainesPackAImporter.map((dom) => (
                    <span key={dom} className="status status--neutral">
                      {dom}
                    </span>
                  ))}
                </div>
              ) : null}
              <div className="alert alert--info" role="note" style={{ margin: 0 }}>
                Les règles seront importées en brouillon sans publication automatique.
              </div>
              <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
                <button
                  type="button"
                  id="btn-confirmer-import-pack"
                  className="btn btn--primary btn--sm"
                  disabled={importEnCours}
                  onClick={() => void confirmerImportPack()}
                >
                  {importEnCours ? 'Import en cours…' : 'Confirmer l’import'}
                </button>
                <button
                  type="button"
                  className="btn btn--ghost btn--sm"
                  disabled={importEnCours}
                  onClick={() => setPackAImporter(null)}
                >
                  Annuler
                </button>
              </div>
            </div>
          ) : null}

          {rapportImport ? (
            <div
              className="card"
              role="status"
              aria-label="Rapport d’import du pack de règles"
              style={{
                marginBottom: 14,
                borderLeft: '4px solid #16a34a',
                display: 'flex',
                flexDirection: 'column',
                gap: 10,
              }}
            >
              <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                <h3 style={{ margin: 0, fontSize: '0.98rem' }}>Rapport d’import du pack</h3>
                <button
                  type="button"
                  className="btn btn--ghost btn--sm"
                  onClick={() => setRapportImport(null)}
                >
                  Fermer le rapport
                </button>
              </div>
              <div className="small">
                <strong>{rapportImport.importes}</strong> importé(s) ·{' '}
                <strong>{rapportImport.crees}</strong> créé(s) ·{' '}
                <strong>{rapportImport.brouillons_mis_a_jour}</strong> brouillon(s) mis à jour
              </div>
              {rapportImport.details.length > 0 ? (
                <div className="table-wrap">
                  <table className="table">
                    <thead>
                      <tr>
                        <th>Modèle</th>
                        <th>Domaine</th>
                        <th>Résultat</th>
                        <th>Version</th>
                      </tr>
                    </thead>
                    <tbody>
                      {rapportImport.details.map((d) => {
                        const st = libelleStatutImportPack(d.action);
                        return (
                          <tr key={`${d.code}-${d.objet_type}`}>
                            <td>
                              <strong>{d.libelle || d.code}</strong>
                              <div className="small muted">{d.code}</div>
                            </td>
                            <td>{libellesDomaines.get(d.objet_type) ?? d.objet_type}</td>
                            <td>
                              <span className={`status status--${st.ton}`}>{st.texte}</span>
                            </td>
                            <td>v{d.numero_version}</td>
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              ) : null}
            </div>
          ) : null}

          {domainesRegles.length === 0 ? (
            <EmptyState title="Aucun domaine de règles métier disponible">
              Vérifiez la configuration du service de workflow ou importez un pack JSON.
            </EmptyState>
          ) : null}

          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(auto-fit, minmax(340px, 1fr))',
              gap: 16,
            }}
          >
            {domainesRegles.map((a) => {
              const meta = metaDomaineRegles(a.objet_type);
              const liste = modelesParType.get(a.objet_type) ?? [];
              const modeleActif = liste.find((m) => m.actif) ?? liste[0] ?? null;
              const estMoteur = a.mode === 'MOTEUR';
              const enCreation = creationRapideEnCours === a.objet_type;

              return (
                <article
                  key={a.objet_type}
                  className="card"
                  style={{
                    display: 'flex',
                    flexDirection: 'column',
                    justifyContent: 'space-between',
                    gap: 14,
                    borderTop: `3px solid ${meta.accentFg}`,
                  }}
                >
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
                    <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'flex-start', gap: 10 }}>
                      <div style={{ display: 'flex', alignItems: 'center', gap: 10 }}>
                        <div
                          style={{
                            width: 40,
                            height: 40,
                            borderRadius: 10,
                            background: meta.accentBg,
                            color: meta.accentFg,
                            border: `1px solid ${meta.accentBorder}`,
                            display: 'grid',
                            placeItems: 'center',
                            flexShrink: 0,
                          }}
                        >
                          <IconeDomaine type={meta.icone} />
                        </div>
                        <div>
                          <h3 style={{ margin: 0, fontSize: '1.02rem' }}>{a.libelle}</h3>
                          <span className={estMoteur ? 'status status--success' : 'status status--neutral'}>
                            {estMoteur ? 'Circuit paramétré (Actif)' : 'Circuit standard'}
                          </span>
                        </div>
                      </div>
                    </div>

                    <p className="small muted" style={{ margin: 0, lineHeight: 1.45 }}>
                      {meta.description}
                    </p>

                    <div
                      style={{
                        padding: '10px 12px',
                        borderRadius: 8,
                        background: '#f8fafc',
                        border: '1px solid #e2e8f0',
                        fontSize: '0.84rem',
                      }}
                    >
                      {modeleActif ? (
                        <div style={{ display: 'flex', flexDirection: 'column', gap: 4 }}>
                          <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', gap: 8, flexWrap: 'wrap' }}>
                            <Link to={`/app/parametres/workflows/${modeleActif.id}`}>
                              <strong>{modeleActif.libelle}</strong>
                            </Link>
                            <span className={`status status--${modeleActif.actif ? 'success' : 'neutral'}`}>
                              {modeleActif.actif ? 'Actif' : 'Inactif'}
                            </span>
                          </div>
                          <div className="small muted">
                            Version publiée :{' '}
                            <strong>
                              {modeleActif.version_publiee_numero != null ? `v${modeleActif.version_publiee_numero}` : 'Aucune'}
                            </strong>
                            {modeleActif.brouillon_numero != null ? ` · Brouillon v${modeleActif.brouillon_numero}` : ''}
                            {a.modifie_le ? ` · ${formatDateHeure(a.modifie_le)}` : ''}
                          </div>
                        </div>
                      ) : (
                        <span className="muted">
                          Aucune politique configurée pour ce domaine.
                        </span>
                      )}
                    </div>

                    {liste.length > 1 ? (
                      <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                        <div className="small" style={{ fontWeight: 600, color: '#475569' }}>
                          Tous les modèles ({liste.length})
                        </div>
                        {liste.map((m) => (
                          <div
                            key={m.id}
                            style={{
                              display: 'flex',
                              justifyContent: 'space-between',
                              alignItems: 'center',
                              gap: 8,
                              padding: '6px 8px',
                              borderRadius: 6,
                              border: '1px solid #e2e8f0',
                            }}
                          >
                            <Link to={`/app/parametres/workflows/${m.id}`} className="small">
                              <strong>{m.libelle}</strong>
                            </Link>
                            <div style={{ display: 'flex', gap: 4, flexWrap: 'wrap' }}>
                              <Link to={`/app/parametres/workflows/${m.id}`} className="btn btn--secondary btn--sm">
                                {lectureSeule ? 'Consulter' : 'Ouvrir'}
                              </Link>
                              {!lectureSeule ? (
                                <>
                                  <button type="button" className="btn btn--ghost btn--sm" onClick={() => void basculerActif(m)}>
                                    {m.actif ? 'Désactiver' : 'Activer'}
                                  </button>
                                  {m.version_publiee_numero == null ? (
                                    <button type="button" className="btn btn--ghost btn--sm" onClick={() => void supprimer(m)}>
                                      Supprimer
                                    </button>
                                  ) : null}
                                </>
                              ) : null}
                            </div>
                          </div>
                        ))}
                      </div>
                    ) : null}
                  </div>

                  <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap', alignItems: 'center', paddingTop: 4 }}>
                    {modeleActif ? (
                      <Link
                        to={`/app/parametres/workflows/${modeleActif.id}`}
                        className="btn btn--primary btn--sm"
                      >
                        {lectureSeule ? 'Consulter les règles' : 'Configurer les règles'}
                      </Link>
                    ) : !lectureSeule ? (
                      <button
                        type="button"
                        className="btn btn--primary btn--sm"
                        disabled={enCreation}
                        onClick={() => void creerPolitiqueRapide(a)}
                      >
                        {enCreation ? 'Création…' : 'Créer la politique de règles'}
                      </button>
                    ) : null}

                    {!lectureSeule ? (
                      <button
                        type="button"
                        className="btn btn--secondary btn--sm"
                        onClick={() => void basculerMode(a)}
                      >
                        {estMoteur ? 'Revenir au Circuit standard' : 'Passer en Circuit paramétré'}
                      </button>
                    ) : null}

                    {!lectureSeule && modeleActif && liste.length === 1 ? (
                      <>
                        <button
                          type="button"
                          className="btn btn--ghost btn--sm"
                          onClick={() => void basculerActif(modeleActif)}
                        >
                          {modeleActif.actif ? 'Désactiver' : 'Activer'}
                        </button>
                        {modeleActif.version_publiee_numero == null ? (
                          <button
                            type="button"
                            className="btn btn--ghost btn--sm"
                            onClick={() => void supprimer(modeleActif)}
                          >
                            Supprimer
                          </button>
                        ) : null}
                      </>
                    ) : null}
                  </div>
                </article>
              );
            })}
          </div>
        </section>
      ) : null}

      {/* Univers 2 : Circuits d'approbation */}
      {!chargement && afficherCircuits ? (
        <section aria-label="Circuits d’approbation">
          <div
            style={{
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'flex-end',
              gap: 12,
              flexWrap: 'wrap',
              marginBottom: 12,
            }}
          >
            <div>
              <h2 style={{ margin: '0 0 2px 0', fontSize: '1.12rem' }}>Circuits d’approbation</h2>
              <p className="small muted" style={{ margin: 0 }}>
                Étapes de validation humaine, délais, escalades et notifications pour les demandes RH.
              </p>
            </div>
            <div style={{ display: 'flex', gap: 10, alignItems: 'center' }}>
              <label htmlFor="wf-filtre-type" className="field-label" style={{ margin: 0 }}>Filtrer par type</label>
              <select
                id="wf-filtre-type"
                className="field-input"
                style={{ maxWidth: 260 }}
                value={filtreType}
                onChange={(e) => setFiltreType(e.target.value)}
              >
                <option value="">Tous les circuits</option>
                {circuitsValidation.map((a) => (
                  <option key={a.objet_type} value={a.objet_type}>{a.libelle}</option>
                ))}
              </select>
            </div>
          </div>

          {circuitsFiltres.length === 0 ? (
            <EmptyState title="Aucun circuit d’approbation correspondant">
              Ajustez le filtre ou vérifiez la configuration du service de workflow.
            </EmptyState>
          ) : (
            circuitsFiltres.map((a) => {
              const liste = modelesParType.get(a.objet_type) ?? [];
              const estMoteur = a.mode === 'MOTEUR';
              return (
                <section key={a.objet_type} className="card" style={{ marginBottom: 14 }}>
                  <div style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 12, marginBottom: 12 }}>
                    <div>
                      <h3 style={{ margin: 0 }}>{a.libelle}</h3>
                      <span className="small muted">
                        Mode actif :{' '}
                        <strong className={estMoteur ? 'status status--success' : 'status status--neutral'}>
                          {estMoteur ? 'Circuit paramétré' : 'Circuit standard'}
                        </strong>
                        {a.modifie_le ? ` · modifié le ${formatDateHeure(a.modifie_le)}` : ''}
                      </span>
                    </div>
                    {!lectureSeule ? (
                      <button
                        type="button"
                        className={estMoteur ? 'btn btn--secondary btn--sm' : 'btn btn--primary btn--sm'}
                        onClick={() => void basculerMode(a)}
                      >
                        {estMoteur ? 'Revenir au Circuit standard' : 'Passer en Circuit paramétré'}
                      </button>
                    ) : null}
                  </div>

                  {liste.length === 0 ? (
                    <p className="muted small" style={{ margin: 0 }}>Aucun modèle défini pour ce type d’objet.</p>
                  ) : (
                    <div className="table-wrap">
                      <table className="table">
                        <thead>
                          <tr>
                            <th>Modèle</th>
                            <th>Sous-type</th>
                            <th>Statut</th>
                            <th>Version publiée</th>
                            <th>Brouillon</th>
                            <th>Modifié le</th>
                            <th>Actions</th>
                          </tr>
                        </thead>
                        <tbody>
                          {liste.map((m) => (
                            <tr key={m.id}>
                              <td>
                                <Link to={`/app/parametres/workflows/${m.id}`}>
                                  <strong>{m.libelle}</strong>
                                </Link>
                                <div className="small muted">{m.code}</div>
                              </td>
                              <td>{m.sous_type ? libelleSousTypeModele(m.sous_type) : 'Tous'}</td>
                              <td>
                                <span className={`status status--${m.actif ? 'success' : 'neutral'}`}>
                                  {m.actif ? 'Actif' : 'Inactif'}
                                </span>
                              </td>
                              <td>{m.version_publiee_numero != null ? `v${m.version_publiee_numero}` : 'Aucune'}</td>
                              <td>{m.brouillon_numero != null ? `v${m.brouillon_numero}` : '—'}</td>
                              <td>{formatDateHeure(m.modifie_le)}</td>
                              <td>
                                <div style={{ display: 'flex', gap: 6, flexWrap: 'wrap' }}>
                                  <Link to={`/app/parametres/workflows/${m.id}`} className="btn btn--secondary btn--sm">
                                    {lectureSeule ? 'Consulter' : 'Ouvrir'}
                                  </Link>
                                  {!lectureSeule ? (
                                    <>
                                      <button
                                        type="button"
                                        className="btn btn--ghost btn--sm"
                                        onClick={() => void basculerActif(m)}
                                      >
                                        {m.actif ? 'Désactiver' : 'Activer'}
                                      </button>
                                      {m.version_publiee_numero == null ? (
                                        <button
                                          type="button"
                                          className="btn btn--ghost btn--sm"
                                          onClick={() => void supprimer(m)}
                                        >
                                          Supprimer
                                        </button>
                                      ) : null}
                                    </>
                                  ) : null}
                                </div>
                              </td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}
                </section>
              );
            })
          )}
        </section>
      ) : null}
    </div>
  );
}
