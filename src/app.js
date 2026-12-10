// Setter sammen Ønskelisten: ruterne, innloggingen og den felles feilhåndtereren.
import express from 'express';
import { konfig } from './konfig.js';
import { krevInnlogget, krevRolle } from './tilgang.js';
import { barnRuter } from './ruter/barn.js';
import { onskeRuter } from './ruter/onsker.js';
import { delingRuter } from './ruter/deling.js';
import { eksportRuter } from './ruter/eksport.js';

export const app = express();
app.use(express.json({ limit: '100kb' }));

app.get('/helse', (req, res) => res.json({ ok: true }));

app.use('/barn', krevInnlogget, barnRuter);
app.use('/onsker', krevInnlogget, onskeRuter);
app.use('/deling', delingRuter);
app.use('/eksport', krevInnlogget, krevRolle('verksmester'), eksportRuter);

// Felles feilhåndterer. Rutene sender feil hit med next(e).
// Forventede feil har status under 500 og en melding skrevet for brukeren.
// Alt annet logges her og får en generell melding, så interne detaljer ikke lekker.
app.use((e, req, res, next) => {
  if (e.status && e.status < 500) {
    return res.status(e.status).json({ feil: e.message });
  }
  console.error(`[feil] ${req.method} ${req.path}`, e);
  res.status(500).json({ feil: 'Noe gikk galt i verkstedet' });
});

if (process.argv[1] === new URL(import.meta.url).pathname) {
  app.listen(konfig.port, () => console.log(`Ønskelisten lytter på :${konfig.port}`));
}
