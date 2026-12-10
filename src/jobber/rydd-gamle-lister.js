// Sletter ønskelister som er eldre enn de to siste årene, med ønskene på dem,
// og barna som da ikke har noen liste igjen. Se §9 Oppbevaring i retningslinjene.
//
//   node src/jobber/rydd-gamle-lister.js                 sletter
//   node src/jobber/rydd-gamle-lister.js --provekjoring  viser hva som ville blitt slettet
import { hentAlle, hentEn, transaksjon, utfor } from '../db.js';
import { innevarendeAr } from '../frister.js';
import { loggHendelse } from '../logg.js';

// Én plassholder per verdi: (?, ?, ?). Verdiene går som parametere.
const plassholdere = (verdier) => verdier.map(() => '?').join(', ');

export function ryddGamleLister({ provekjoring = false, na = new Date() } = {}) {
  // Vi beholder listene fra i år og i fjor. Alt eldre går.
  const forsteAr = innevarendeAr(na) - 1;
  const gamle = hentAlle('SELECT id, barn_id FROM lister WHERE ar < ?', [forsteAr]);
  const listeIder = gamle.map((liste) => liste.id);
  const barnIder = [...new Set(gamle.map((liste) => liste.barn_id))];
  const resultat = { forsteAr, lister: listeIder.length, onsker: 0, barn: 0, provekjoring };

  if (listeIder.length) {
    const iListene = `liste_id IN (${plassholdere(listeIder)})`;
    // Barn som har en liste fra i år eller i fjor, blir stående.
    const utenNyListe = `id IN (${plassholdere(barnIder)}) AND id NOT IN (SELECT barn_id FROM lister WHERE ar >= ?)`;
    resultat.onsker = hentEn(`SELECT COUNT(*) AS antall FROM onsker WHERE ${iListene}`, listeIder).antall;
    resultat.barn = hentEn(`SELECT COUNT(*) AS antall FROM barn WHERE ${utenNyListe}`, [...barnIder, forsteAr]).antall;

    if (!provekjoring) {
      transaksjon(() => {
        utfor(`DELETE FROM onsker WHERE ${iListene}`, listeIder);
        utfor(`DELETE FROM lister WHERE id IN (${plassholdere(listeIder)})`, listeIder);
        utfor(`DELETE FROM barn WHERE ${utenNyListe}`, [...barnIder, forsteAr]);
      });
    }
  }

  loggHendelse('rydding', resultat);
  return resultat;
}

if (process.argv[1] === new URL(import.meta.url).pathname) {
  const resultat = ryddGamleLister({ provekjoring: process.argv.includes('--provekjoring') });
  const hva = resultat.provekjoring ? 'Ville slettet' : 'Slettet';
  console.log(`${hva} ${resultat.lister} lister, ${resultat.onsker} ønsker og ${resultat.barn} barn fra før ${resultat.forsteAr}.`);
}
