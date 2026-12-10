// Ryddingen etter §9 Oppbevaring. Tiden står fast på 9. desember 2026, så
// listene fra 2026 og 2025 skal bli stående, og alt fra 2024 og eldre gå.
import { test, before } from 'node:test';
import assert from 'node:assert/strict';

process.env.DATABASEFIL = ':memory:';
process.env.OKT_HEMMELIGHET = 'nissetest-0f3c9a7e5b1d4c8a9e2f6b0d7a3c5e1f';

const { hentAlle, utfor } = await import('../src/db.js');
const { ryddGamleLister } = await import('../src/jobber/rydd-gamle-lister.js');

const NA = new Date('2026-12-09T12:00:00Z');

before(() => {
  const barn = (id) =>
    utfor('INSERT INTO barn (id, foresatt_id, fornavn, fodselsdato, adresse, postnummer) VALUES (?, ?, ?, ?, ?, ?)', [
      id, 10, `Testbarn ${id}`, '2016-01-01', 'Testveien 1', '0001',
    ]);
  const liste = (id, barnId, ar) => utfor('INSERT INTO lister (id, barn_id, ar) VALUES (?, ?, ?)', [id, barnId, ar]);
  const onske = (listeId, tittel) => utfor('INSERT INTO onsker (liste_id, tittel) VALUES (?, ?)', [listeId, tittel]);

  barn(1); // bare en liste fra 2024: skal slettes
  liste(1, 1, 2024);
  onske(1, 'Akebrett');
  onske(1, 'Lue');
  barn(2); // liste fra 2023 og fra i fjor: barnet blir stående
  liste(2, 2, 2023);
  onske(2, 'Puslespill');
  liste(3, 2, 2025);
  onske(3, 'Sykkel');
  barn(3); // nytt barn uten liste: blir stående
});

test('prøvekjøring teller, men sletter ingenting', () => {
  const resultat = ryddGamleLister({ provekjoring: true, na: NA });
  assert.deepEqual(resultat, { forsteAr: 2025, lister: 2, onsker: 3, barn: 1, provekjoring: true });
  assert.equal(hentAlle('SELECT id FROM lister').length, 3);
});

test('sletter listene fra før i fjor, og barn uten liste igjen', () => {
  ryddGamleLister({ na: NA });
  assert.deepEqual(hentAlle('SELECT id FROM lister ORDER BY id').map((l) => l.id), [3]);
  assert.deepEqual(hentAlle('SELECT tittel FROM onsker').map((o) => o.tittel), ['Sykkel']);
  assert.deepEqual(hentAlle('SELECT id FROM barn ORDER BY id').map((b) => b.id), [2, 3]);
});

test('en ny kjøring finner ingenting å slette', () => {
  const resultat = ryddGamleLister({ na: NA });
  assert.equal(resultat.lister, 0);
  assert.equal(resultat.barn, 0);
});
