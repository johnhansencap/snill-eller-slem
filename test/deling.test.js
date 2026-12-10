// Tester for delingslenkene. Samme oppsett som onsker.test.js.
import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';

process.env.DATABASEFIL = ':memory:';
process.env.OKT_HEMMELIGHET = 'nissetest-0f3c9a7e5b1d4c8a9e2f6b0d7a3c5e1f';

const { app } = await import('../src/app.js');
const { utfor } = await import('../src/db.js');
const { signerOkt } = await import('../src/tilgang.js');

const FORESATT = { brukerId: 10, rolle: 'foresatt' };

let server;
let base;

before(() => {
  utfor('INSERT INTO barn (id, foresatt_id, fornavn, fodselsdato, adresse, postnummer) VALUES (?, ?, ?, ?, ?, ?)', [
    1, 10, 'Testbarn', '2018-12-24', 'Testveien 1', '0001',
  ]);
  utfor('INSERT INTO lister (id, barn_id, ar) VALUES (?, ?, ?)', [1, 1, 2026]);
  utfor('INSERT INTO onsker (liste_id, tittel, prioritet) VALUES (?, ?, ?)', [1, 'Akebrett', 1]);
  server = app.listen(0);
  base = `http://localhost:${server.address().port}`;
});

after(() => server.close());

function kall(metode, sti, okt) {
  const headers = {};
  if (okt) headers.cookie = `okt=${signerOkt({ ...okt, utloper: Date.now() + 60_000 })}`;
  return fetch(base + sti, { method: metode, headers });
}

test('foresatt kan dele listen til barnet sitt', async () => {
  const svar = await kall('POST', '/deling/lister/1', FORESATT);
  assert.equal(svar.status, 201);
  const { lenke } = await svar.json();
  assert.match(lenke, /^https:\/\/onskelisten\.example\/deling\//);
});

test('delt lenke viser fornavn og ønsker uten innlogging', async () => {
  const { lenke } = await (await kall('POST', '/deling/lister/1', FORESATT)).json();
  const svar = await kall('GET', `/deling/${lenke.split('/').at(-1)}`);
  assert.equal(svar.status, 200);
  const innhold = await svar.json();
  assert.equal(innhold.fornavn, 'Testbarn');
  assert.equal(innhold.onsker.length, 1);
  assert.equal(innhold.adresse, undefined);
});

test('ukjent lenke gir 404', async () => {
  const svar = await kall('GET', '/deling/finnes-ikke');
  assert.equal(svar.status, 404);
});
