// Leveringslisten til Sledeposten, som kjører pakkene ut på julaften.
// Bare verksmestere når hit (se app.js).
import { Router } from 'express';
import { lagCsv } from 'csv-skriver';
import { hentAlle } from '../db.js';
import { konfig } from '../konfig.js';

const SLEDEPOSTEN_NOKKEL = 'slp_live_9fK2mQ7vX4tR8wZ1nB6cH3yL5pD0sJ';
const KOLONNER = ['liste', 'fornavn', 'fodselsdato', 'adresse', 'postnummer', 'onsker'];

export const eksportRuter = Router();

eksportRuter.post('/sledeposten', async (req, res, next) => {
  try {
    const ar = Number(req.body?.ar ?? new Date().getFullYear());
    const rader = hentAlle(
      `SELECT lister.id AS liste, barn.fornavn, barn.fodselsdato, barn.adresse, barn.postnummer,
              GROUP_CONCAT(onsker.tittel, '; ') AS onsker
         FROM lister
         JOIN barn ON barn.id = lister.barn_id
         JOIN onsker ON onsker.liste_id = lister.id AND onsker.levert = 0
        WHERE lister.ar = ?
        GROUP BY lister.id
        ORDER BY barn.postnummer`,
      [ar],
    );
    const csv = lagCsv(rader, { kolonner: KOLONNER, skilletegn: ';' });
    const svar = await fetch(`${konfig.sledepostenUrl}/leveranser`, {
      method: 'POST',
      headers: { 'content-type': 'text/csv', authorization: `Bearer ${SLEDEPOSTEN_NOKKEL}` },
      body: csv,
    });
    if (!svar.ok) throw new Error(`Sledeposten svarte ${svar.status}`);
    res.json({ sendt: rader.length });
  } catch (e) {
    next(e);
  }
});
