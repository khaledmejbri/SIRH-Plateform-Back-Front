import type { CatalogueWorkflow, ErreurDefinition, EtapeDefinition } from '../../api/workflowApi';
import { resumeCondition } from '../../workflow/conditions';
import { libelleActionEcheance, libelleRegleIntervenant } from '../../workflow/libelles';

export type PropsGrapheCircuitWorkflow = {
  etapes: ReadonlyArray<EtapeDefinition>;
  etapeIndex: number;
  catalogue: CatalogueWorkflow;
  objetType: string;
  erreursParEtape: ReadonlyMap<number, ErreurDefinition[]>;
  onSelectEtape: (index: number) => void;
};

function badgeTypeEtape(type: string): { libelle: string; bg: string; fg: string; border: string } {
  switch (type) {
    case 'VALIDATION':
      return { libelle: 'Validation', bg: '#eff6ff', fg: '#1d4ed8', border: '#bfdbfe' };
    case 'TACHE':
      return { libelle: 'Tâche', bg: '#f0fdfa', fg: '#0f766e', border: '#99f6e4' };
    case 'TACHES_PARALLELES':
      return { libelle: 'Parallèle', bg: '#eef2ff', fg: '#4338ca', border: '#c7d2fe' };
    case 'INFORMATION':
      return { libelle: 'Information', bg: '#f8fafc', fg: '#475569', border: '#cbd5e1' };
    default:
      return { libelle: 'Étape', bg: '#f8fafc', fg: '#475569', border: '#cbd5e1' };
  }
}

function libelleDelaiCourt(delai: EtapeDefinition['delai']): string | null {
  if (!delai || typeof delai.duree !== 'number' || delai.duree <= 0) return null;
  if (delai.unite === 'JOURS_OUVRES') {
    return `${delai.duree} j ouvré${delai.duree > 1 ? 's' : ''}`;
  }
  return `${delai.duree} h`;
}

function FlecheLiaison({ couleur = '#94a3b8' }: { couleur?: string }) {
  return (
    <svg
      width="32"
      height="24"
      viewBox="0 0 32 24"
      aria-hidden="true"
      style={{ flexShrink: 0, display: 'block' }}
    >
      <line x1="2" y1="12" x2="25" y2="12" stroke={couleur} strokeWidth="2" strokeLinecap="round" />
      <path d="M21 7 L27 12 L21 17" fill="none" stroke={couleur} strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
    </svg>
  );
}

/**
 * Diagramme visuel interactif (100 % HTML/CSS + SVG natif) d’un circuit d’approbation.
 * Cliquer sur une carte ou appuyer sur Entrée/Espace/Flèches sélectionne l’étape dans PanneauEtape.
 */
export default function GrapheCircuitWorkflow({
  etapes,
  etapeIndex,
  catalogue,
  objetType,
  erreursParEtape,
  onSelectEtape,
}: PropsGrapheCircuitWorkflow) {
  const aValidation = etapes.some((e) => e.type === 'VALIDATION');

  return (
    <section
      className="card"
      aria-label="Diagramme visuel du circuit d’approbation"
      style={{
        marginBottom: 16,
        padding: 16,
        backgroundImage: 'radial-gradient(#cbd5e1 0.85px, transparent 0.85px)',
        backgroundSize: '18px 18px',
        backgroundColor: '#fafcff',
      }}
    >
      <div
        style={{
          display: 'flex',
          justifyContent: 'space-between',
          alignItems: 'center',
          gap: 12,
          flexWrap: 'wrap',
          marginBottom: 12,
        }}
      >
        <div>
          <h3 style={{ margin: 0, fontSize: '0.98rem' }}>Parcours visuel du circuit</h3>
          <p className="small muted" style={{ margin: '2px 0 0 0' }}>
            Cliquez sur une étape pour modifier ses paramètres ci-dessous.
          </p>
        </div>
        <span className="chip chip--neutral">
          {etapes.length} étape{etapes.length > 1 ? 's' : ''}
        </span>
      </div>

      <div
        role="list"
        aria-label="Étapes du circuit"
        style={{
          display: 'flex',
          alignItems: 'center',
          gap: 0,
          overflowX: 'auto',
          padding: '8px 4px 12px 4px',
        }}
      >
        {/* Nœud de départ : Soumission */}
        <div
          role="listitem"
          style={{
            flexShrink: 0,
            display: 'inline-flex',
            alignItems: 'center',
            gap: 8,
            padding: '10px 16px',
            borderRadius: 999,
            background: '#0f172a',
            color: '#ffffff',
            fontWeight: 600,
            fontSize: '0.85rem',
            boxShadow: 'var(--shadow-sm)',
          }}
        >
          <svg width="14" height="14" viewBox="0 0 16 16" aria-hidden="true">
            <circle cx="8" cy="8" r="5" fill="#60a5fa" />
          </svg>
          Soumission
        </div>

        {etapes.length === 0 ? (
          <>
            <FlecheLiaison />
            <div
              role="listitem"
              style={{
                padding: '10px 16px',
                borderRadius: 10,
                border: '1.5px dashed #cbd5e1',
                background: '#ffffff',
                color: '#475569',
                fontSize: '0.85rem',
                flexShrink: 0,
              }}
            >
              Aucune étape configurée
            </div>
          </>
        ) : (
          etapes.map((et, idx) => {
            const active = idx === etapeIndex;
            const nbErr = (erreursParEtape.get(idx) ?? []).length;
            const badge = badgeTypeEtape(et.type);
            const delaiTexte = libelleDelaiCourt(et.delai);
            const aEscalade = Boolean(et.a_echeance?.action && et.a_echeance.action !== 'RIEN');
            const texteCondition = et.condition ? resumeCondition(et.condition, catalogue, undefined, objetType) : null;
            const intervenantTexte =
              et.type === 'TACHES_PARALLELES'
                ? `${(et.taches ?? []).length} tâche${(et.taches ?? []).length > 1 ? 's' : ''} parallèle${(et.taches ?? []).length > 1 ? 's' : ''}`
                : et.type === 'INFORMATION'
                  ? (et.public ?? []).length > 0
                    ? `${(et.public ?? []).length} destinataire${(et.public ?? []).length > 1 ? 's' : ''}`
                    : 'Diffusion informative'
                  : libelleRegleIntervenant(et.intervenants);

            return (
              <div key={`${et.code}-${idx}`} role="listitem" style={{ display: 'flex', alignItems: 'center', flexShrink: 0 }}>
                <FlecheLiaison couleur={active ? '#2563eb' : '#94a3b8'} />
                <button
                  type="button"
                  aria-current={active ? 'step' : undefined}
                  aria-label={`Étape ${idx + 1} : ${et.libelle || 'Sans titre'} (${badge.libelle})${nbErr > 0 ? `, ${nbErr} erreur${nbErr > 1 ? 's' : ''}` : ''}`}
                  onClick={() => onSelectEtape(idx)}
                  onKeyDown={(e) => {
                    if (e.key === 'ArrowRight' && idx < etapes.length - 1) {
                      e.preventDefault();
                      onSelectEtape(idx + 1);
                    } else if (e.key === 'ArrowLeft' && idx > 0) {
                      e.preventDefault();
                      onSelectEtape(idx - 1);
                    }
                  }}
                  style={{
                    textAlign: 'left',
                    width: 224,
                    minHeight: 112,
                    padding: '12px 13px',
                    borderRadius: 12,
                    border: active ? '2px solid #2563eb' : nbErr > 0 ? '1.5px solid #dc2626' : '1px solid #cbd5e1',
                    background: active ? '#eff6ff' : '#ffffff',
                    boxShadow: active
                      ? '0 0 0 3px rgba(37, 99, 235, 0.14), var(--shadow-md)'
                      : 'var(--shadow-sm)',
                    display: 'flex',
                    flexDirection: 'column',
                    gap: 6,
                    cursor: 'pointer',
                    position: 'relative',
                    transition: 'border-color 140ms ease, box-shadow 140ms ease, background 140ms ease',
                  }}
                >
                  {/* Ligne haute : numéro + type + pastille erreurs */}
                  <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 6, width: '100%' }}>
                    <div style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
                      <span
                        style={{
                          width: 22,
                          height: 22,
                          borderRadius: 999,
                          background: active ? '#2563eb' : '#0f172a',
                          color: '#ffffff',
                          fontSize: '0.72rem',
                          fontWeight: 700,
                          display: 'inline-flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          flexShrink: 0,
                        }}
                      >
                        {idx + 1}
                      </span>
                      <span
                        style={{
                          fontSize: '0.7rem',
                          fontWeight: 700,
                          padding: '2px 7px',
                          borderRadius: 999,
                          background: badge.bg,
                          color: badge.fg,
                          border: `1px solid ${badge.border}`,
                        }}
                      >
                        {badge.libelle}
                      </span>
                    </div>

                    {nbErr > 0 ? (
                      <span
                        aria-label={`${nbErr} erreur${nbErr > 1 ? 's' : ''}`}
                        style={{
                          minWidth: 20,
                          height: 20,
                          padding: '0 6px',
                          borderRadius: 999,
                          background: '#dc2626',
                          color: '#ffffff',
                          fontSize: '0.72rem',
                          fontWeight: 700,
                          display: 'inline-flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                        }}
                      >
                        {nbErr}
                      </span>
                    ) : null}
                  </div>

                  {/* Titre de l'étape */}
                  <div
                    style={{
                      fontWeight: 700,
                      fontSize: '0.88rem',
                      color: '#0f172a',
                      lineHeight: 1.25,
                      overflow: 'hidden',
                      textOverflow: 'ellipsis',
                      display: '-webkit-box',
                      WebkitLineClamp: 2,
                      WebkitBoxOrient: 'vertical',
                    }}
                  >
                    {et.libelle || `Étape ${idx + 1}`}
                  </div>

                  {/* Intervenant résumé */}
                  <div
                    style={{
                      fontSize: '0.76rem',
                      color: '#475569',
                      display: 'inline-flex',
                      alignItems: 'center',
                      gap: 4,
                    }}
                  >
                    <svg width="12" height="12" viewBox="0 0 16 16" aria-hidden="true" style={{ flexShrink: 0 }}>
                      <circle cx="8" cy="5.5" r="2.75" fill="none" stroke="currentColor" strokeWidth="1.5" />
                      <path d="M3 13.5c0-2.6 2.2-4.2 5-4.2s5 1.6 5 4.2" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" />
                    </svg>
                    <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                      {intervenantTexte}
                    </span>
                  </div>

                  {/* Pilules condition / délai / escalade */}
                  {texteCondition || delaiTexte || aEscalade ? (
                    <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4, marginTop: 2 }}>
                      {texteCondition ? (
                        <span
                          title={texteCondition}
                          style={{
                            maxWidth: '100%',
                            overflow: 'hidden',
                            textOverflow: 'ellipsis',
                            whiteSpace: 'nowrap',
                            fontSize: '0.68rem',
                            fontWeight: 600,
                            padding: '2px 7px',
                            borderRadius: 6,
                            background: '#fef3c7',
                            color: '#92400e',
                            border: '1px solid #fcd34d',
                          }}
                        >
                          {texteCondition.replace(/^si\s+/i, 'SI ')}
                        </span>
                      ) : null}
                      {delaiTexte ? (
                        <span
                          title={
                            aEscalade
                              ? `Délai : ${delaiTexte} · À l’échéance : ${libelleActionEcheance(et.a_echeance?.action)}`
                              : `Délai : ${delaiTexte}`
                          }
                          style={{
                            fontSize: '0.68rem',
                            fontWeight: 600,
                            padding: '2px 7px',
                            borderRadius: 6,
                            background: '#f1f5f9',
                            color: '#334155',
                            border: '1px solid #cbd5e1',
                          }}
                        >
                          ⏱ {delaiTexte}
                          {aEscalade ? ` · ${libelleActionEcheance(et.a_echeance?.action)}` : ''}
                        </span>
                      ) : aEscalade ? (
                        <span
                          style={{
                            fontSize: '0.68rem',
                            fontWeight: 600,
                            padding: '2px 7px',
                            borderRadius: 6,
                            background: '#fff7ed',
                            color: '#9a3412',
                            border: '1px solid #fdba74',
                          }}
                        >
                          {libelleActionEcheance(et.a_echeance?.action)}
                        </span>
                      ) : null}
                    </div>
                  ) : null}
                </button>
              </div>
            );
          })
        )}

        {/* Sorties finales */}
        <FlecheLiaison couleur="#15803d" />
        <div
          role="listitem"
          style={{
            display: 'flex',
            flexDirection: 'column',
            gap: 6,
            flexShrink: 0,
          }}
        >
          <div
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              gap: 6,
              padding: '7px 14px',
              borderRadius: 999,
              background: '#dcfce7',
              color: '#166534',
              border: '1px solid #86efac',
              fontWeight: 700,
              fontSize: '0.82rem',
            }}
          >
            <span aria-hidden="true">✓</span>
            Approuvée
          </div>
          {aValidation ? (
            <div
              style={{
                display: 'inline-flex',
                alignItems: 'center',
                gap: 6,
                padding: '7px 14px',
                borderRadius: 999,
                background: '#fee2e2',
                color: '#b91c1c',
                border: '1px solid #fca5a5',
                fontWeight: 700,
                fontSize: '0.82rem',
              }}
            >
              <span aria-hidden="true">✕</span>
              Refusée
            </div>
          ) : null}
        </div>
      </div>
    </section>
  );
}
