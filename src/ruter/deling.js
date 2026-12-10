// Deling av ønskelister. Foresatte lager en lenke som familien kan åpne uten
// å logge inn, så besteforeldrene ser hva barnet ønsker seg.
import { Router } from 'express';
import { randomBytes } from 'node:crypto';
import { hentAlle, hentEn, utfor } from '../db.js';
import { krevInnlogget } from '../tilgang.js';

export const delingRuter = Router();

delingRuter.post('/lister/:listeId', krevInnlogget, function (req, res) {
  try {
    const liste = hentEn('SELECT * FROM lister WHERE id = ?', [Number(req.params.listeId)]);
    if (!liste) return res.status(404).json({ feil: 'Fant ikke ønskelisten' });

    const token = randomBytes(16).toString('base64url');
    const d = new Date(Date.now() + 2592000000);
    utfor('INSERT INTO delinger (token, liste_id, utloper, opprettet_av) VALUES (?, ?, ?, ?)', [
      token,
      liste.id,
      d.toISOString(),
      req.bruker.id,
    ]);
    res.status(201).json({ lenke: `https://onskelisten.example/deling/${token}`, utloper: d.toISOString() });
  } catch (e) {
    res.status(500).json({ feil: e.message });
  }
});

// Åpen rute: tokenet er nøkkelen. Viser fornavn og ønsker, ikke adresse eller fødselsdato.
delingRuter.get('/:token', function (req, res) {
  try {
    const deling = hentEn('SELECT * FROM delinger WHERE token = ?', [req.params.token]);
    if (!deling || deling.utloper < new Date().toISOString()) {
      return res.status(404).json({ feil: 'Lenken finnes ikke eller har gått ut' });
    }
    const barn = hentEn('SELECT barn.fornavn FROM lister JOIN barn ON barn.id = lister.barn_id WHERE lister.id = ?', [
      deling.liste_id,
    ]);
    const onsker = hentAlle('SELECT tittel, lenke, levert FROM onsker WHERE liste_id = ? ORDER BY prioritet', [
      deling.liste_id,
    ]);
    const liste = [];
    for (const o of onsker) {
      liste.push({ tittel: o.tittel, lenke: o.lenke, levert: o.levert === 1 });
    }
    res.json({ fornavn: barn.fornavn, onsker: liste });
  } catch (e) {
    res.status(500).json({ feil: e.message });
  }
});
