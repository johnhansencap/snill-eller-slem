# Arbeidsregler for Claude i dette repoet

Vi jobber i Java-versjonen (`java/src/main/java/nisseverksted/`). De andre språkene er fjernet.

## Verifiser hver endring

For **hver** endring Claude gjør i koden, promptene eller nissene:

1. Kompiler og kjør verkstedet: `cd java && ./gradlew run --args="PR #<nr> har kommet inn. Er den snill eller slem?"`.
   Velg den eller de PR-ene som best viser endringen. Endrer du noe som kan påvirke dommen, kjør alle tre (#212, #213, #214).
2. Les resultatet og loggen i `logg/verksted.js`. Sjekk at endringen faktisk virker, ikke bare at den kompilerer.
3. Finner du feil, svakheter eller forbedringer: rett dem.
4. Kjør på nytt og gjenta til du er fornøyd. Si fra hvor mange runder det tok og hva som ble rettet.
5. Rapporter ærlig hvis noe ikke ble verifisert, for eksempel fordi API-nøkkelen mangler.

Målingen er den raskeste måten å verifisere dommer og funn på: `./gradlew maal` kjører alle tre PR-ene og sammenligner med `data/fasit.json` (dekning av krav, falske alarmer, riktig dom). `--args="212"` kjører én, `MAAL_GJENTA=2` gjentar for å se om dommen er stabil, og `--args="--omscor"` vurderer lagrede anmeldelser på nytt uten kall til modellen. Ukjente brudd i rapporten må leses av et menneske: er de ekte, legg dem i fasiten, ellers rett prompten.

Husk at et kall koster tokens (ca. 35 000 inn per kjøring). Ikke kjør om uten grunn.

## Forventede dommer (se SCORING-PLAN.md)

- #212: slem. #213: snill. #214: slem.
- #213 skal ikke gi falske alarmer. SQL med bare `?`-plassholdere i en mal-streng er ikke injeksjon.
- Stil (§8) er forslag, aldri krav. Den nyeste retningslinjen gjelder når to sier ulikt.

## Git

- Commit og push bare når brukeren ber om det.
- Ikke commit `.env`, `logg/` eller `.idea/`.
- Hver nisse er sin egen `static final Oppsett` i `Verksted.java`. Små commits, `git pull --rebase` før push.

## Nivå 3

- Nissene som kjører samtidig: `Agent.kjørSamtidig`. Verksmesteren må sende alle oppdragene i samme runde.
- Verksmesteren avslutter med en ```funn-json-blokk (`Anmeldelse.java`). GitHub-kommentarene og målingen leser den.
- GitHub (`GitHub.java`): tørrkjøring som standard (`logg/github-pr<nr>.json`). Poster bare med `GITHUB_POST=1`, `GITHUB_TOKEN` og `GITHUB_REPO`. Reviewen sendes alltid som COMMENT. Aldri post uten at brukeren ber om det.
