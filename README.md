# RRhub

En lille app-hub til to personer, der deler en husstand. Hvert program er et modul i samme app med ét login. Det første modul er en madplan: opskrifter, ugeplan og indkøbsliste.

Bygget med Java 21, Spring Boot 3, PostgreSQL 16 og almindelig HTML/CSS/JavaScript. Planen for version 1 står i [docs/plan-v1.md](docs/plan-v1.md).

## Skærmbilleder

<table>
  <tr>
    <td><img src="docs/screenshots/ugeplan.jpg" width="200" alt="Ugeplanen med en ret pr. dag og rester fra mandag om onsdagen"></td>
    <td><img src="docs/screenshots/opskrifter.jpg" width="200" alt="Opskriftslisten med søgning og favoritter"></td>
    <td><img src="docs/screenshots/opskrift.jpg" width="200" alt="En opskrift med portioner og ingredienser i grupper"></td>
    <td><img src="docs/screenshots/indkoebsliste.jpg" width="200" alt="Indkøbslisten samlet fra ugens retter og sorteret efter butikkens afdelinger"></td>
  </tr>
  <tr>
    <td>Ugeplan</td>
    <td>Opskrifter</td>
    <td>Opskrift</td>
    <td>Indkøbsliste</td>
  </tr>
</table>

Skærmbillederne er fra en demo med opdigtede opskrifter. Madfotos fra [Unsplash](https://unsplash.com) af Ben Lei, Caroline Attwood, Svitlana, Cala, Luna Hu og Nick Nice.

## Funktioner

- **Opskrifter** med ingrediensgrupper, rodede mængder ("2-3 gulerødder", "1 dåse"), billeder og favoritter. Hele teksten fra fx en video kan sættes ind, så deler appen den selv op i navn, ingredienser og trin.
- **Ingredienserne står ved det trin, de bruges i**, og mængderne skaleres, når antallet af portioner ændres.
- **Kogetilstand** med ét trin ad gangen, swipe mellem trin, timere, der startes fra teksten ("35 min"), og skærmen holdt tændt.
- **Del-opskrifter**, fx "1 portion guacamole", der bruger en anden opskrift som ingrediens.
- **Ugeplan** med en ret pr. dag, antal personer, rester fra en tidligere dag og "vælg selv"-fyld, der kan tilpasses den enkelte dag.
- **Indkøbsliste**, der laves af ugeplanen, lægger ens varer sammen, regner i pakker og sorteres efter butikkens afdelinger.
- **Fælles brug:** to personer kan krydse af på listen samtidig uden at miste hinandens ændringer.
- **App på hjemmeskærmen (PWA)**, der også viser sidst hentede data uden net.

## Teknisk

- **Lagdelt Spring Boot-backend** (controller, service, repository) med et REST-API, validering og danske fejlbeskeder ved hvert felt.
- **Egen parser til ingredienser og trin**, der læser mængder, enheder, intervaller og grupper og kobler ingredienserne til trinene og til et varekatalog med aliasser.
- **Samtidighed:** ændringer låser ugen eller listen i databasen, og listen hentes med polling og et revisionsnummer, så kun ændringer sendes.
- **Sikkerhed:** login via Clerk (JWT), adgang kun for husstandens medlemmer, og serveren tjekker og genkoder uploadede billeder uden EXIF.
- **Tests:** JUnit og Mockito i backend, databasetests mod en rigtig PostgreSQL og Node-tests af frontendens logik.
- **Drift:** Docker Compose på en VPS bag Caddy med HTTPS og en krypteret backup hver nat til Backblaze B2.
- **Dokumentation:** [klassediagram, ER-diagram, use cases, domænemodel og sekvensdiagrammer](docs/oversigt.md).

## Hvad jeg lærte

- At dele et projekt op i små trin med en plan ([plan-v1.md](docs/plan-v1.md)) og en branch pr. trin, så der hele tiden er noget, der virker.
- At tekst fra den virkelige verden er rodet. Ingrediensparseren skulle kunne klare intervaller, pakkeord, grupper og mærkelige tegn, og testene var det, der gjorde det muligt at ændre den uden at ødelægge noget.
- At to personer, der bruger appen samtidig, kræver, at man tænker over låsning og over, hvad der sker, når to ændringer kommer på samme tid.
- At sætte en app i drift med HTTPS, backup og en gendannelse, der faktisk er afprøvet.

## Udviklet med AI

Projektet er udviklet i samarbejde med AI-værktøjer, primært [Claude Code](https://claude.com/claude-code). Jeg har stået for idé, krav og beslutninger, og AI-værktøjerne har hjulpet med at planlægge, skrive, teste og gennemgå koden.

## Start lokalt

Kræver Docker. Maven og Java behøver ikke være installeret.

```
cp .env.example .env
docker compose up --build
```

Åbn http://localhost:8082. Databasen kører på port 5434 på din computer.

Skemaet i `database/schema.sql` (og de opdigtede testdata i `database/seed-dev.sql`) køres kun første gang, når databasen er tom.

> **Brug aldrig `docker compose down -v`.** `-v` sletter databasens volume og dermed alle opskrifter, planer og billeder. Dev-databasen har rigtige opskrifter fra 13. nov. Brug `docker compose down` (uden `-v`) eller `docker compose stop`.

Ændringer i en eksisterende database kommer som migrationer i `database/migrations/`. Sådan køres de: [docs/udvikling.md](docs/udvikling.md#ændringer-i-databasen-migrationer).

## Tests

```
docker run --rm -v "$PWD":/app -w /app maven:3.9-eclipse-temurin-21 mvn -q test
```

JavaScript-testene af frontendens logik køres med Node uden afhængigheder:

```
docker run --rm -v "$PWD":/app -w /app node:22-alpine node --test "src/test/js/*.test.mjs"
```

Databasetestene kræver en midlertidig PostgreSQL. Fremgangsmåden står i [docs/udvikling.md](docs/udvikling.md#databasetests) sammen med vejledningen til migrationer.

## Login (Clerk)

Login klares af [Clerk](https://clerk.com). Opret en Clerk-app og sæt i `.env`:

- `CLERK_PUBLISHABLE_KEY`: den offentlige nøgle fra Clerk-dashboardet (API keys), `pk_test_...`. Adressen på Clerk-appen læses ud af nøglen, så der skal ikke stå andet.
- `CLERK_AUTHORIZED_PARTIES`: de adresser, appen bruges fra (kommasepareret). Lokalt `http://localhost:8082`.
- `HOUSEHOLD_MEMBERS`: husstandens medlemmer som `user_xxx:A,user_yyy:B` (Clerk-bruger-id og 1-3 bogstavers initialer). Bruger-id'et står under Users i Clerk-dashboardet.

Kun brugere på `HOUSEHOLD_MEMBERS` har adgang. Andre, der er logget ind i Clerk, får 403. Listen læses ved opstart, så genstart appen efter en ændring (`docker compose up -d`). En ugyldig liste stopper opstarten med en fejl, der siger hvilket medlem der er galt.

Sæt Clerk-appen til **Access mode = Invite-only** (Configure → User & authentication → Access mode i Clerk-dashboardet), så ingen selv kan oprette en konto, og invitér medlemmerne manuelt.

## Deploy

RRhub kører på en VPS bag en Caddy, der allerede findes (fra et andet projekt), med `docker-compose.prod.yml` og `.env.prod` (se `.env.prod.example`). Hele fremgangsmåden står trin for trin i [docs/deploy.md](docs/deploy.md): DNS, Clerks produktionsinstans, det fælles netværk med Caddy, overførsel af koden, flytning af data fra dev-databasen med skift af Clerk-id'er (`deploy/remap-clerk-ids.sql`), firewall, hukommelse og opdateringer.

Backup: hver nat krypteres et `pg_dump` med age og uploades til Backblaze B2 (14 dages opbevaring). Opsætning, gendannelsestest på Mac'en (`deploy/backup/restore-local.sh`) og gendannelse til produktion står i [docs/backup.md](docs/backup.md).

## Dokumentation

- [docs/plan-v1.md](docs/plan-v1.md): planen for version 1, trin for trin
- [docs/udviklingslog.md](docs/udviklingslog.md): hvad hvert trin har tilføjet, med API og regler
- [docs/udvikling.md](docs/udvikling.md): migrationer og databasetests
- [docs/oversigt.md](docs/oversigt.md): diagrammer og modeller
