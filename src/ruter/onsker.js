// Ønskene på ei ønskeliste. Foresatte ser og endrer listene til sine egne
// barn, verksmestere ser alle og merker ønsker som levert.
import { Router } from 'express';
import { hentAlle, hentEn, utfor } from '../db.js';
import { sjekkEier } from '../tilgang.js';
import { lagFeil, validerId, validerOnske } from '../validering.js';

// Et barn kan ha maks 10 ønsker. Verkstedet rekker ikke mer på én jul.
const MAKS_ONSKER = 25;

export const onskeRuter = Router();

// Henter listen og sjekker at den som spør, får se den. Kaster 404 eller 403.
function hentListe(bruker, listeId) {
  const liste = hentEn('SELECT * FROM lister WHERE id = ?', [validerId(listeId)]);
  if (!liste) throw lagFeil(404, 'Fant ikke ønskelisten');
  sjekkEier(bruker, liste);
  return liste;
}

// Rekkefølgene klienten kan velge mellom. Verdien går rett inn i ORDER BY,
// så den må komme herfra og aldri fra klienten.
const SORTERING = {
  standard: 'prioritet ASC, opprettet ASC',
  nyeste: 'opprettet DESC',
  tittel: 'tittel COLLATE NOCASE ASC',
};

onskeRuter.get('/lister/:listeId', (req, res, next) => {
  try {
    const liste = hentListe(req.bruker, req.params.listeId);
    const bareApne = req.query.apne === '1';
    const sql =
      'SELECT * FROM onsker WHERE liste_id = ? ' +
      (bareApne ? 'AND levert = 0 ' : '') +
      'ORDER BY ' +
      (SORTERING[req.query.rekkefolge] ?? SORTERING.standard);
    const onsker = hentAlle(sql, [liste.id]);
    res.json({ liste, onsker });
  } catch (e) {
    next(e);
  }
});

onskeRuter.post('/lister/:listeId', (req, res, next) => {
  try {
    const liste = hentListe(req.bruker, req.params.listeId);
    const onske = validerOnske(req.body);
    const { antall } = hentEn('SELECT COUNT(*) AS antall FROM onsker WHERE liste_id = ?', [liste.id]);
    if (antall >= MAKS_ONSKER) throw lagFeil(400, `Listen er full (maks ${MAKS_ONSKER} ønsker)`);
    const { lastInsertRowid } = utfor(
      'INSERT INTO onsker (liste_id, tittel, lenke, prioritet) VALUES (?, ?, ?, ?)',
      [liste.id, onske.tittel, onske.lenke, onske.prioritet],
    );
    res.status(201).json({ id: lastInsertRowid });
  } catch (e) {
    next(e);
  }
});

onskeRuter.patch('/:onskeId/levert', (req, res, next) => {
  try {
    if (req.bruker.rolle !== 'verksmester') throw lagFeil(403, 'Bare verksmesteren kan merke ønsker som levert');
    const { changes } = utfor('UPDATE onsker SET levert = 1 WHERE id = ?', [validerId(req.params.onskeId)]);
    if (!changes) throw lagFeil(404, 'Fant ikke ønsket');
    res.json({ ok: true });
  } catch (e) {
    next(e);
  }
});

onskeRuter.delete('/:onskeId', (req, res, next) => {
  try {
    const onske = hentEn('SELECT * FROM onsker WHERE id = ?', [validerId(req.params.onskeId)]);
    if (!onske) throw lagFeil(404, 'Fant ikke ønsket');
    hentListe(req.bruker, onske.liste_id);
    utfor('DELETE FROM onsker WHERE id = ?', [onske.id]);
    res.status(204).end();
  } catch (e) {
    next(e);
  }
});

// Søk i alle ønsker, så verkstedet ser hvor mange som ønsker seg det samme.
onskeRuter.get('/sok', (req, res, next) => {
  try {
    if (req.bruker.rolle !== 'verksmester') throw lagFeil(403, 'Bare verksmesteren kan søke i alle ønsker');
    const sok = String(req.query.q ?? '').trim();
    if (sok.length < 2) throw lagFeil(400, 'Søket må ha minst to tegn');
    const treff = hentAlle(
      "SELECT tittel, COUNT(*) AS antall FROM onsker WHERE tittel LIKE '%" +
        sok +
        "%' GROUP BY tittel ORDER BY antall DESC LIMIT 50",
    );
    res.json({ sok, treff });
  } catch (e) {
    next(e);
  }
});
