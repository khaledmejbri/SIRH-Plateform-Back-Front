import type { ValeurLibelle } from '../api/parametresApi';
import { valeursActives } from '../utils/parametresStore';

/**
 * Correspondance unique des variables de type LISTE vers les référentiels paramétrables (D-W7-07).
 * Toute autre variable LISTE utilise une saisie libre de codes contrôlée par {@link estCodeListeValide}.
 */
export const REFERENTIEL_PAR_VARIABLE: Readonly<Record<string, string>> = {
  type_conge: 'TYPE_CONGE',
  type_document: 'TYPE_DOCUMENT',
};

const MOTIF_CODE_LISTE = /^[A-Z0-9_-]{1,40}$/;
const MOTIF_UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Vrai si la valeur correspond à un UUID standard (ex. identifiant de site de pointage). */
export function estUuidListe(valeur: string): boolean {
  return MOTIF_UUID.test(valeur.trim());
}

/** Même règle que le serveur (D-W3-05 / régimes svc-presence) : code technique (A-Z, 0-9, _, -, 1..40) ou UUID valide. */
export function estCodeListeValide(code: string): boolean {
  const propre = code.trim();
  return MOTIF_CODE_LISTE.test(propre) || MOTIF_UUID.test(propre);
}

/** Retourne le code de référentiel associé à une variable de type LISTE, ou null si saisie libre. */
export function referentielPourVariable(nomVariable: string): string | null {
  return REFERENTIEL_PAR_VARIABLE[nomVariable] ?? null;
}

/** Options disponibles depuis le cache de paramétrage pour une variable LISTE connue. */
export function optionsVariableListe(nomVariable: string): ValeurLibelle[] {
  const ref = referentielPourVariable(nomVariable);
  if (!ref) return [];
  return valeursActives(ref);
}

/** Libellé d'un sous-type de modèle (code de type de congé ou de document) ; le code brut en dernier recours. */
export function libelleSousTypeModele(code: string): string {
  for (const variable of Object.keys(REFERENTIEL_PAR_VARIABLE)) {
    const o = optionsVariableListe(variable).find((x) => x.code === code);
    if (o) return o.libelle;
  }
  return code;
}
