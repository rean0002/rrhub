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

## Start lokalt

Kræver Docker. Maven og Java behøver ikke være installeret.

```
cp .env.example .env
docker compose up --build
```

Åbn http://localhost:8082. Databasen kører på port 5434 på din computer.

Skemaet i `database/schema.sql` (og de opdigtede testdata i `database/seed-dev.sql`) køres kun første gang, når databasen er tom.

> **Brug aldrig `docker compose down -v`.** `-v` sletter databasens volume og dermed alle opskrifter, planer og billeder. Dev-databasen har rigtige opskrifter fra 13. nov. Brug `docker compose down` (uden `-v`) eller `docker compose stop`.

### Ændringer i databasen (migrationer)

`database/schema.sql` har altid hele skemaet til en ny, tom database. En ændring af en tabel, der allerede findes, kommer også som en migration i `database/migrations/` med navnet `ÅÅÅÅ-MM-DD-navn.sql`. Migrationerne kan køres flere gange uden skade (`IF NOT EXISTS`) og kører i én transaktion. Hibernate tjekker ved opstart, at tabellerne passer (`ddl-auto=validate`), så appen starter ikke, før migrationen er kørt.

1. **Tag en backup** (mappen `backups/` er ikke i git):

   ```
   mkdir -p backups
   docker compose exec -T db sh -c 'pg_dump -Fc -U "$POSTGRES_USER" -d "$POSTGRES_DB"' > backups/rrhub-$(date +%F-%H%M).dump
   ls -l backups/
   ```

   Tjek, at filen ikke er tom. Den kan lægges tilbage med
   `docker compose exec -T db sh -c 'pg_restore --clean --if-exists -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < backups/<fil>.dump`.

2. **Kør migrationen** og byg appen igen:

   ```
   docker compose exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < database/migrations/2026-11-13-del-opskrift.sql
   docker compose up -d --build app
   ```

Kør altid alle migrationer, før `schema.sql` køres igen på en eksisterende database. Ellers fejler skemaet på et indeks til en kolonne, som kun migrationen tilføjer.

| Migration | Ændring |
|---|---|
| `2026-11-13-del-opskrift.sql` | `recipe_ingredient.component_recipe_id` til del-opskrifter (trin 6h) med CHECK-regler og indeks |
| `2026-11-19-tilpas-dag.sql` | Ny tabel `recipe_adjustment` til dagens tilpasning (trin 7e). Rører ingen eksisterende data |

Tilføjer en ændring kun en ny tabel (som `recipe_image` i trin 6d eller `shopping_list` i trin 9), kan `schema.sql` også køres igen, fordi den kun opretter det, der mangler:

```
docker compose exec -T db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < database/schema.sql
docker compose up -d --build app
```

## Tests

```
docker run --rm -v "$PWD":/app -w /app maven:3.9-eclipse-temurin-21 mvn -q test
```

Testene kræver ingen database. Undtagelsen er `ShoppingListDatabaseTest` (indkøbslisten og samtidige afkrydsninger mod en rigtig PostgreSQL) `RecipeComponentDatabaseTest` (del-opskrifter, databasens regler og samtidige PUT) og `DayAdjustmentDatabaseTest` (dagens tilpasning, trin 7e), som kun kører, når `RRHUB_TEST_DATABASE_URL` er sat. Den sletter data, så brug altid en midlertidig database og aldrig den fra `docker compose`:

```
docker network create rrhub-test
docker run -d --rm --name rrhub-test-db --network rrhub-test \
  -e POSTGRES_DB=rrhub_test -e POSTGRES_USER=rrhub_test -e POSTGRES_PASSWORD=rrhub_test \
  -v "$PWD/database/schema.sql":/docker-entrypoint-initdb.d/01-schema.sql:ro postgres:16
docker run --rm --network rrhub-test -e RRHUB_TEST_DATABASE_URL=jdbc:postgresql://rrhub-test-db:5432/rrhub_test \
  -v "$PWD":/app -w /app maven:3.9-eclipse-temurin-21 mvn -q test
docker stop rrhub-test-db && docker network rm rrhub-test
```

JavaScript-testene (mængder og skalering i `js/amount.js`, formularens logik i `js/recipe-text.js`, billedets hjælpere i `js/recipe-image.js`, trinene og kogetilstanden i `js/recipe-steps.js`, ugeplanens logik i `js/week-plan.js`, dagens tilpasning i `js/day-adjust.js` og `js/day-recipe.js`, swipe mellem ugerne i `js/week-swipe.js`, indkøbslistens logik i `js/shopping-list.js`, timerne i kogetilstanden i `js/step-timers.js` og `js/cook-timers.js` service workerens regler i `sw.js` , Clerk-nøglen og -scripts i `js/clerk.js`, sidste kendte data i `js/page-cache.js` og at alle imports mellem modulerne findes) køres med Node uden afhængigheder:

```
docker run --rm -v "$PWD":/app -w /app node:22-alpine node --test "src/test/js/*.test.mjs"
```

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

## Hvad der virker nu (trin 7f, 7g, 7e, 7d, 12, 10b, 10, 6h og 6i)

### Tilpas til i dag på Tavlen og opskriften fra dagen (trin 7g og 7f)

Følger `design/v1b/tilpas-dag.html` og `tilpas-dag-spec.md`. Faste valg (7h) er ikke bygget endnu.

- **Tavlen:** en dag med egen ret får mærket **Vælg fyld** (lille lys pille, når en "vælg selv"-gruppe ikke har noget valgt) eller **Tilpasset** (stille tekst). Har dagen begge, vises kun Vælg fyld; restedage, ude og tomme dage har intet mærke. Mærket står også i feltets `aria-label`. Søndagens brede felt med billede tager ikke længere hele bredden til billedet.
- **Arket:** under den valgte ret ("4 portioner med rester tirsdag") står **Vælg fyld** (afkrydsning, 52 px rækker, "2 af 3 valgt" eller "Intet valgt. Fyldet kommer ikke på indkøbslisten.") og **Tilpas til i dag** (foldet sammen med antal ændringer). Foldet ud: ret en mængde (enheden ligger fast, "Som i opskriften: 250 g", Enter/OK, Esc fortryder), × fjerner med Fortryd indtil Gem, **+ Tilføj en linje** (tolkes af serveren som i formularen) og "Findes ikke længere i opskriften" med Fjern (foldes ud af sig selv). Mængderne er til dagens portioner inkl. rester og følger personerne i arket. Ret-vælgeren hedder **Skift ret**.
- **Ét Gem:** alt ændrer kun kladden. Gem sender én `PUT` af dagen; `adjustments` og `adjustmentsForRecipeId` kommer kun med, når tilpasningen er ændret ("Luk", når intet er ændret). Har dagen fyld eller rettelser, gemmes et tryk på en anden ret ikke med det samme; arket siger "Mandagens fyld og rettelser forsvinder, når du gemmer." 400 ved en linje vises som "Skinke: …", 409 viser serverens tekst og henter arket igen med kladden lagt ovenpå, og uden net står "Mandag blev ikke gemt. Tjek forbindelsen, og prøv igen." med kladden urørt. Restedage har ingen fyld- eller tilpas-sektion ("Fyld og rettelser følger mandag."). Et tal eller en linje, der er skrevet, men ikke bekræftet med OK/Tilføj, gemmes også med Gem (kan det ikke læses, stopper Gem med fejlen ved linjen). Lige før Gem hentes dagen igen, og kladden lægges ovenpå, så kun det, man selv har ændret, overskriver den andens tilpasning; passer en rettelse ikke længere, stopper Gem og viser den under "Findes ikke længere". En mængde læses efter samme regel som parseren ("1.250" er 1250, "1,25" er 1,25) og sendes normaliseret.
- **Opskriften fra dagen:** "Se opskriften" i arket åbner `opskrift.html?id=13&dato=2026-11-16`, som henter dagens version (`GET /api/weeks/{uge}/days/{dag}`): boksen "Tilpasset til mandag" med ændringerne og "Se opskriften uden tilpasning", portionerne starter på dagens i alt ("2 mandag og 2 rester tirsdag"), fjernede og ikke valgte linjer er væk (også fra trinenes fede mængder), rettede mængder har den gamle streget over, og tilføjede linjer står under "Tilføjet til mandag". Intet valgt: "Intet fyld valgt til onsdag." med link til ugeplanen. Fra en restedag vises kildedagens version under "Rester fra mandag". Kogetilstanden bruger samme version og har "Tilpasset til mandag" på startfladen. Tilbage-knappen går til ugen. Har dagen ikke retten længere, vises opskriften som uden dag med "Mandag har ikke længere denne ret."; kan dagen ikke hentes, vises den med "Dagens tilpasning kunne ikke hentes. Opskriften vises uden."
- **Cache:** opskriften fra en dag gemmes sammen med dagen under sin egen nøgle (`dag.<id>-<dato>`), aldrig under opskriftens, og slettes som resten.
- Logikken ligger i `js/day-adjust.js` (kladden, det der sendes, mængder, 409-sammenfletning) og `js/day-recipe.js` (dagens version af opskriften og boksen) og er testet. Mærket er `dayMark` i `js/week-plan.js`.
- **Kendte grænser:** mængden på en tilføjet linje kan ikke rettes (fjern og tilføj den igen), og fyld fravælges under "Vælg fyld" (ingen × ved fyldet i "Tilpas til i dag").

### Tilpas til i dag, backend (trin 7e)

En dag med en ret kan tilpasses uden at ændre opskriften: vælg fyld, fjern en linje, ret en mængde eller tilføj en linje. Arket på Tavlen (7g) og opskriften fra dagen (7f) er beskrevet ovenfor. **Trin 7e deployes ikke alene, men sammen med 7f og 7g:** indkøbslisten tager kun det valgte fyld med, og uden arket kan fyldet ikke vælges, så en ret med en "vælg selv"-gruppe ville miste hele gruppen på listen. Ugeplanen og de andre sider virker uændret (de nye felter i svarene ignoreres). **Kør migrationen `2026-11-19-tilpas-dag.sql` først** (se "Ændringer i databasen"). Den opretter tabellen `recipe_adjustment`, og appen starter ikke uden den.

- **Gemmes pr. dag** som ændringer (CHOOSE, REMOVE, CHANGE, ADD), der peger på linjen med gruppe og navn, ikke med id. Står samme navn to gange i en gruppe, skilles linjerne ad med deres nummer (`occurrence`). Rettes opskriften, gælder tilpasningen stadig. Findes linjen ikke længere, eller har den fået en anden enhed, ignoreres ændringen og vises som "findes ikke længere" (`stale`).
- **Vælg fyld:** i en "vælg selv"-gruppe kommer kun det valgte på indkøbslisten. Er intet valgt, kommer intet fra gruppen, og ugen viser `needsChoice`. En del-opskrifts egne "vælg selv"-grupper tæller som alle valgt.
- **Mængder** gemmes som skrevet med antallet af personer, de var til (`forPersons`), og skaleres til dagens personer inkl. rester: 200 g til 2 på en dag til 2 med rester til 2 giver 400 g. En tilføjet linje ("1 dåse majs") tolkes som i formularen og kobles til en vare, hvis den findes.
- **Rester** bruger kildedagens version. En restedag kan ikke selv tilpasses (400).
- **Skifter dagen ret**, eller bliver den rester, tom eller ude, slettes tilpasningen. Slettes retten eller dagen, gør databasen det samme.
- **API:** `GET /api/weeks/{uge}/days/{dag}` giver dagens linjer med markeringer og de gemte ændringer. `PUT` på dagen tager `adjustments: [...]` (højst 100) og erstatter dagens tilpasning; uden feltet er den uændret, så en side åbnet før opdateringen ikke sletter noget, og en tom liste på en dag uden egen ret ændrer ingenting. Med `adjustmentsForRecipeId` giver PUT 409, hvis dagen har fået en anden ret imens. Ugen har `adjusted` og `needsChoice` på hver dag. En vare fra en anden husstand giver 400, en linje fra en ældre udgave af retten 409 ("Testpizza er ændret, mens du tilpassede …"), og en dag, der ikke er hjemme, 404. En tilføjet del-opskrift ("1 portion guacamole") eller en for lang linje giver 400. Eksempler i `http/requests.http`.
- **Indkøbslisten** regnes med dagens version ved hver planændring og "Opdater liste". Afkrydsninger bevares som før, og "fra hvilke retter" viser stadig kun rettens navn.

### "Vælg selv"-grupper (trin 7d)

En ingrediensgruppe kan markeres som "vælg selv", fx fyldet på en pizza, hvor I vælger for hver dag. **Kør migrationen `2026-11-18-vaelg-selv.sql` først** (se "Ændringer i databasen"). Den tilføjer kolonnen `recipe_ingredient.choosable` (standard false) uden at røre de gemte opskrifter, og appen starter ikke uden den.

- **Skriv det i teksten:** `Fyld (vælg):` som gruppeoverskrift gør gruppen til "vælg selv". Gruppen hedder stadig "Fyld" ("(vælg)" gemmes ikke i navnet), og store og små bogstaver er ligegyldige (plan-v1, regel 1).
- **Formularen:** i forhåndsvisningen har hver gruppe med mindst to linjer kontakten **Vælg selv**. Den skriver "(vælg)" ind i eller ud af gruppens overskrift i tekstfeltet og tolker igen, så teksten er sandheden. En gemt "vælg selv"-gruppe åbnes igen med "(vælg)" i overskriften. En gruppe med én linje kan godt være "vælg selv", hvis "(vælg)" skrives i teksten (så er linjen valgfri), og den får så også kontakten, så den kan slås fra.
- **Opskriften og kogetilstanden:** gruppen viser mærket "vælg selv" ved navnet og alle sine linjer.
- **Indkøbslisten** tager kun dagens valg med (trin 7e, se "Tilpas til i dag" nedenfor). Er intet valgt, kommer intet fra gruppen på listen.
- **API:** `choosable` på hver ingrediens i `POST /api/recipes/parse`, `POST`/`PUT /api/recipes` og `GET /api/recipes/{id}`. Ved gem skal feltet altid stå der; mangler det, svarer serveren 400 "Siden er forældet. Kopiér teksten, og genindlæs siden.", så en side åbnet før opdateringen ikke kan gøre en "vælg selv"-gruppe almindelig. `choosable: true` uden gruppe, eller forskellig i samme gruppe, giver 400 ved `ingredients[i].choosable`.

### Samme ingrediens ved flere trin

En ingrediens kan nu stå ved flere trin, fx "Hak løget" og "Kom løget i gryden". **Kør migrationen `2026-11-18-ingrediens-flere-trin.sql` først** (se "Ændringer i databasen"). Den flytter de gemte koblinger fra kolonnen `recipe_ingredient.step_id` til den nye tabel `step_ingredient` uden at miste nogen, og appen starter ikke uden den.

- **Automatisk kobling:** parseren kobler en ingrediens til hvert trin, der nævner den, ikke kun det første. En gruppe kobles stadig samlet kun til det første trin, der tydeligt nævner den, så "server gryderetten" til sidst ikke trækker hele gryderetten med; men en ingrediens, som et senere trin selv nævner ("server med ris"), kobles også dér (plan-v1, regel 11).
- **Formularen:** × fjerner ingrediensen fra det ene trin, og "+ Tilføj" tilføjer den, også når den allerede står ved et andet trin (den bliver stående dér). Vælgeren viser, hvilke trin den står ved ("· trin 1 og 3"). Chippen har kun mængden ved det første trin. Gemte koblinger vinder ved genåbning som før.
- **Opskriften og kogetilstanden:** mængden står kun ved det første trin. Ved de senere trin står kun navnet ("løg") i listen under trinnet og i "Til dette trin", og ordet i teksten er fedt uden mængde ("Steg **løget**"), så det ikke ligner den dobbelte mængde. En del-opskrift koblet til flere trin får sine trin sat ind efter det første.
- **Indkøbslisten** tæller hver ingrediens én gang som før.
- **API:** `stepIndex` er erstattet af `stepIndexes: [0, 2]` (tom liste = intet trin) i `POST /api/recipes/parse`, `POST`/`PUT /api/recipes` og `GET /api/recipes/{id}`. Et trin, der ikke findes, giver 400 ved `ingredients[i].stepIndexes`; samme trin to gange tæller som ét.

### Swipe mellem uger og fast tilbage-knap

- **Ugeplanen:** stryg til venstre på tavlen for næste uge og til højre for forrige uge. Det går ad samme vej som pilene (adressen `?uge=`, tilbage-knappen og indlæsningen virker ens). Kun et tydeligt vandret stryg tæller (mindst 60 px, 1,5 gange så langt vandret som lodret, inden for 1 sekund); lodret scroll, tryk på en dag og stryg fra skærmens kant (iPhones "tilbage") skifter aldrig uge, og intet sker, mens arket for en dag er åbent. Tavlen følger fingeren lidt, glider ud og glider ind fra den rigtige side, når den nye uge er hentet; tager det tid, står den gamle uge dæmpet som ved pilene imens. Med "reducer bevægelse" skiftes ugen bare. Er siden zoomet ind, kan man panorere i stedet. Kun berøring, og kun på ugeplanen (ikke på indkøbslisten). Logikken ligger i `js/week-swipe.js` og er testet.
- **Tilbage er altid synlig:** på Opskrifter, Varer og opskriftsformularen står topbjælken fast øverst, når man scroller. På opskriften svæver Tilbage, kameraet og Rediger øverst over billedet og siden (ikke i kogetilstanden). Siderne scroller felter og fejl frem under bjælken (`scroll-padding-top`).

### Trin 12: appen på hjemmeskærmen (PWA)

RRhub kan installeres på telefonens hjemmeskærm og åbner uden browserbjælke.

- **Installér:** på iPhone i Safari: Del → "Føj til hjemmeskærm". På Android i Chrome: menuen → "Installér app". Det kræver https (eller localhost).
- **Manifest og ikoner:** `manifest.webmanifest` (navn "RRhub", start på `/`, standalone, farver fra `css/app.css`) og ikonet, en skål i appens farver. Kilderne er SVG i `design/icons/`, og PNG'erne (192, 512, maskable 512, apple-touch-icon 180, favicon) laves med `docker run --rm -v "$PWD":/app -w /app alpine:3.20 sh scripts/generate-icons.sh`. Samme kilde giver samme filer.
- **Service worker** (`sw.js`, registreres af `js/pwa.js` på alle sider) cacher kun app-skallen: siderne, CSS, JavaScript, fonte, ikoner og manifestet. Aldrig `/api/*` (data, billeder), aldrig Clerk eller andre domæner, kun GET uden Authorization. Sider hentes fra nettet først, så en ny version kommer med det samme efter en deploy; cachen bruges kun, når nettet svigter, serveren svarer 5xx (fx under en deploy), eller et sideskift tager over 4 sekunder. CSS, JS, fonte og ikoner tages fra cachen først. Hver deploy giver en ny `sw.js` med en ny cache, og den gamle slettes. Tilføjes en side eller en JS-fil, skal den med i listerne i `sw.js` (testen tjekker det).
- **Versioner:** Maven sætter byggets tidspunkt ind for `@rrhub.build@` i siderne, `sw.js` og `application.properties` (`pom.xml`). Siderne henter CSS og JS fra `/v/<version>/css/...` og `/v/<version>/js/...` (relative imports i modulerne arver versionen), så en side altid får filer fra samme deploy som sig selv, også fra cachen.
- **Browserens cache** (`core.web.StaticResourceConfig`): CSS og JS med version `max-age` et år og `immutable`; en gammel version får de nuværende filer med `no-cache`. Fonte og ikoner 30 dage (skiftes en, skal den have et nyt navn). Sider og manifest `no-cache`, så browseren spørger serveren og får 304, hvis intet er ændret. 304 bygger på `Last-Modified`, som er filernes tidspunkt i jar-filen (byggetidspunktet). Sættes `project.build.outputTimestamp` (reproducerbare builds), får alle filer samme tidspunkt i hvert byggeri, og så kan en ændret side få 304; skift i så fald til ETag. `/api` har stadig Spring Securitys `no-store`.
- **Login hurtigere** (`js/clerk.js`): Clerk-nøglen (offentlig) huskes i `localStorage` og bruges straks; serveren spørges i baggrunden, og ændres nøglen, genindlæses siden én gang. Clerk hentes, så snart scriptet kører. Clerks UI hentes kun på login-siden (`data-clerk-ui`). Clerk-versionerne står fast (`CLERK_JS_VERSION`, `CLERK_UI_VERSION`), da `clerk-js@6` er en omdirigering, som ikke må gemmes og koster en tur til Clerk ved hvert sideskift. Opdatér dem sammen: åbn `https://<clerk-app>/npm/@clerk/clerk-js@6/dist/clerk.browser.js` og `.../@clerk/ui@1/dist/ui.browser.js` og se, hvilken version de sender videre til.
- **Sidste kendte data** (`js/page-cache.js`): ugeplanen, opskriftslisten (uden søgning og filter), opskriften og indkøbslisten viser det sidste svar fra `localStorage` med det samme, før Clerk er klar, og henter så det friske. Mens visningen er fra cachen, står der "Opdaterer …", og indholdet er låst (`inert`; på indkøbslisten er afkrydsning, slet, tilføj og "Opdater liste" slået fra, og første hentning er altid hele listen, aldrig `?sinceRevision`). Kan friske data ikke hentes: "Viser data fra kl. 14:32 – ingen forbindelse." Kun JSON fra API'et, aldrig billeder eller tokens. Nøglen er `rrhub.cache.v1.<Clerk-bruger-id>.<side>`; uden kendt bruger (`rrhub.lastUser`, sat af `js/clerk.js` efter login) vises intet. Alt slettes ved log ud, ved 401/403, når en anden bruger logger ind, og når Clerk siger, at der ingen session er. Højst fire uger og 20 opskrifter huskes; fyldt lager betyder bare ingen cache. Bevidst valg: uden net kan Clerk ikke bekræfte login, så siden viser de gemte data (låst, med "Viser data fra …"), også hvis sessionen er udløbet imens. De slettes først, når Clerk igen kan svare, at der ingen session er. Det er husstandens egne data på egen telefon. Kan de gemte data ikke tegnes (fx et ændret format), slettes posten, og siden henter friske data som uden cache.
- **Uden net:** en side, der har været åbnet, vises fra cachen med "Kunne ikke kontakte serveren" (eller "Du er offline. Indkøbslisten og opskrifterne kræver net."), og andre sider viser `offline.html`. Siden genindlæser sig selv, når der er net igen, eller appen vises igen (`js/clerk.js`), så appen på hjemmeskærmen ikke hænger fast. Afkrydsning uden net kommer i v2.
- **Serveren:** manifestet, `sw.js`, ikonerne og offline-siden er offentlige (ingen data). Manifestet sendes som `application/manifest+json`, og `sw.js` med `Cache-Control: no-cache` (se `core.web.PwaWebConfig`).
- **iPhone:** `viewport-fit=cover` på alle sider og statuslinjen "default", så indholdet starter under uret. De faste knapper i bunden, kogetilstanden og timerne holder afstand til hjemmeindikatoren, og liggende holder siderne og bjælkerne afstand til notchen (`env(safe-area-inset-*)`).

### Trin 10b: timer i kogetilstanden

En tid i et trin kan startes med ét tryk, mens man laver mad.

- **Tider i teksten** bliver til en lille fersken-markering med et ur: "35 min", "5-6 minutter", "2-3 min.", "ca. 20 min", "et kvarter", "tre kvarter", "en halv time", "1 time", "1½ time", "halvanden time", "1 time og 15 min", "1 t. 15 min", "ca.20 min", "30 sek", "10-15 sek" og engelske "10 minutes" eller "1 hour". "45 minutter til 1 time" og "15 min. – 20 min." er ét interval. "t" for time tæller kun lige efter et tal ("t.eks." gør ikke). Grader ("225 °C"), mængder ("200 g"), mål ("2 cm"), "Trin 2" og klokkeslæt ("kl. 18.30") bliver aldrig til en tid. Det virker også i del-opskrifternes trin, og de fede mængder er uændrede. Har et trin en tid, er linjerne mindst 44 px høje, så hver tid kan rammes på hele linjens højde, og to tider på hver sin linje aldrig overlapper.
- **Et tryk** starter en nedtælling i bunden over Tilbage/Næste: "Trin 3 · 35 min", tiden tilbage (`34:10`, over en time `1:14:58`), **+1 min** og **×** (stop). Har trinnet flere tider, får navnet de to ord før tiden med ("Trin 1 · 8-10 min · kog pasta"). Flere timere kan køre ad gangen (højst 4). Er der allerede 4, erstatter en ny tid den ældste færdige timer (det står over timerne); kører alle fire, står der "Der kører allerede 4 timere. Stop en, før du starter en ny." Et nyt tryk på en tid, der kører, starter ikke en til. Mens timeren kører, er tiden i teksten fyldt fersken.
- **Et interval** ("5-6 minutter") starter på den laveste tid, fordi maden altid kan få et minut mere med +1 min, men ikke kan koge mindre. Skærmlæseren hører "start timer på 5 minutter".
- **Timerne kører videre** på tværs af trin, portionsarket, Tips og Velbekomme, og også hvis man lukker kogetilstanden (de står i bunden igen, når den åbnes). Går en timer, mens kogetilstanden er lukket, står "Tiden er gået: Trin 1 · 3 min" med **Åbn kogetilstand** over ▶ Start på opskriften. Tiden regnes ud fra sluttidspunktet, ikke ved at tælle sekunder, så den passer, når telefonen har været låst. Timerne gemmes i fanen (sessionStorage), så en genindlæsning beholder dem.
- **Når tiden er gået:** rækken bliver fersken med "Færdig" og **OK**, telefonen vibrerer, der lyder tre korte bip, og skærmlæseren siger "Tiden er gået: Trin 3 · 35 min.". Beskeden gentages efter et halvt minut, højst tre gange, indtil man trykker OK. +1 min på en færdig timer giver et minut mere.
- **Kendte grænser:** er appen i baggrunden eller telefonen låst, holder browseren uret tilbage, så bippet kan komme for sent (tiden passer igen, så snart appen vises). Lyden låses op ved første tryk i appen (iOS kræver det), og en iPhone på lydløs kan tie den. Safari på iOS kan ikke vibrere, og Chrome vibrerer først, når der er trykket i siden (ikke lige efter en genindlæsning). Notifikationer er ikke med i v1.
- Logikken ligger i `js/step-timers.js` (find tider) og `js/cook-timers.js` (timerne) og er testet (se "Tests"). Visningen, lyden og vibrationen ligger i `js/cook-timer-ui.js`.

### Trin 6i: del-opskrifter i formularen, på opskriften og i kogetilstanden

Følger `design/v1b/del-opskrift.html` og `del-opskrift-spec.md`. En del-opskrift har sin egen farve (t1-t6 ud fra dens id), som vises som en lille prøve ved navnet, bag trinnummeret og på chippen. Navnet står der altid.

- **Formularen:** ny hjælpetekst "Skriv »1 portion guacamole« for at bruge hele din opskrift på guacamole." I "Sådan læser vi den" står linjen med "Del-opskrift: Guacamole" i guacamolens farve, uden Vælg vare, Opret vare og Skift, og den tæller ikke med i "skal tjekkes". En "portion"-linje uden opskrift er en ukendt ingrediens med teksten "Ingen opskrift hedder »pikantsauce«. Ret navnet, så det står som på opskriften, eller vælg en vare." Bruger en ret sig selv, står "En ret kan ikke bruge sig selv. Fjern linjen." allerede i tolkningen (og tæller som "skal tjekkes"). På trinnet er del-opskriften en chip uden mængde med noten "Guacamoles trin kommer lige efter dette trin."; fjernes chippen, kommer trinene før trin 1. Når en gemt ret åbnes igen, skrives linjen med del-opskriftens navn nu ("1 portion Guacamole", "½ portion …", "2 portioner …"), så den findes igen, også efter en omdøbning, og trinkoblingen holder. Serverens fejl ved `ingredients[i].componentRecipeId` står under linjen.
- **Fejltekster** (server, efter designerens forslag): "Guacamole findes ikke længere. Ret navnet, eller fjern linjen.", "En ret kan ikke bruge sig selv. Fjern linjen.", "Burritobowl har selv en del-opskrift og kan ikke bruges her. Skriv ingredienserne ind i stedet.", "Retten bruges selv i Nachofad og kan derfor ikke have en del-opskrift. Skriv ingredienserne ind i stedet.", "Guacamole står der allerede. Ret antallet på den første linje i stedet." og »1 portion« med danske anførselstegn. 409 ved sletning er uændret.
- **Opskriften:** hver del-opskrift er en ingrediensgruppe efter rettens egne med navnet som link (44 px) til del-opskriften og "1 portion · hele opskriften" under (fx "opskriften 1½ gang" ved 6 personer, "halvdelen af opskriften" ved ½ portion). Selve linjen vises ikke som række, og del-opskriftens tips og "ukendt vare" vises kun på den selv. Dens trin står lige efter det (første) trin, linjen er koblet til (ellers før trin 1), nummereret med resten, med navnet over teksten og nummeret på dens farve. Mængderne skaleres med `gange × personer / rettens portioner`.
- **Kogetilstanden** bruger samme trinliste: "Trin 3 af 5" tæller alle trin, navnet står over overskriften, "Til dette trin" og de resterende streger i fremskridtet står på del-opskriftens farve, og skærmlæseren siger navnet. "Find frem" har del-opskriften som sidste gruppe uden link. Portionsarket, adresserne `#koge-trin-N`, swipe, piletaster og tilbage-knappen virker som før.
- **Navne med komma, parentes eller "+":** parseren prøver først hele teksten efter "portion" mod opskrifternes navne ("1 portion Rødløg, syltede", "1 portion Salsa (mild)") og derefter navnet uden note. Formularen husker desuden de gemte del-opskrifter pr. linje: en uændret linje er stadig en del-opskrift, også hvis parseren ikke kan læse navnet, så en del-opskrift forsvinder aldrig stille ved gem.
- **Interval:** "1-2 portioner peanutsauce" findes som del-opskrift (og kobles ikke til en vare med samme navn), og linjen siger "En del-opskrift kan ikke have et interval. Skriv fx »1 portion«.", allerede i tolkningen og igen fra serveren ved gem.
- **Trinkoblingen** for en del-opskrift følger del-opskriften, ikke linjens tekst, så den holder, når "1 portion" rettes til "2 portioner".
- Logikken ligger i `withComponents`, `viewAmount` og `componentMeta` i `js/recipe-steps.js` og i `js/recipe-text.js` og er testet (se "Tests").

### Trin 6h: del-opskrifter (backend)

En opskrift kan bruge en anden opskrift som ingrediens, fx "1 portion guacamole", så guacamolen kun skal skrives én gang. Visningen i formularen, på opskriften og i kogetilstanden kom i trin 6i (se ovenfor). **Kør migrationen `2026-11-13-del-opskrift.sql` først** (se "Ændringer i databasen").

- **Parseren:** "portion" og "portioner" efter en mængde bliver ordet `portion` (som "fed"). Er teksten efter "portion" (eller navnet uden note) en af husstandens opskrifter (uden forskel på store og små bogstaver og mellemrum), får linjen `componentRecipeId` og `componentRecipeName` i `POST /api/recipes/parse`, og opskriften vinder over en vare med samme navn. "½ portion" virker. Et interval ("1-2 portioner") findes også, men afvises ved gem (trin 6i). Uden match er det en almindelig ukendt ingrediens. En del-opskrift tæller ikke i `unknownCount`.
- **Gem:** `ingredients[i].componentRecipeId` i `POST`/`PUT /api/recipes`. `amount` er antal gange, og linjen gemmes med `unitLabel` "portion" og uden vare, enhed og interval. 400 ved `ingredients[i].componentRecipeId`, hvis opskriften ikke findes i husstanden ("Guacamole findes ikke længere. Ret navnet, eller fjern linjen."), er retten selv, står to gange, har vare, enhed eller interval, eller hvis det ville give to niveauer (en del-opskrift med egne del-opskrifter, eller en ret, der selv bruges som del-opskrift). Kun ét niveau, også når to gemmer samtidig.
- **Hent:** `GET /api/recipes/{id}` har `componentRecipeId` og `componentRecipeName` pr. ingrediens og `components`: én pr. del-opskrift med `recipeId`, `name`, `servings`, `ingredients`, `steps` (med `mentions`) og `notes`, uskaleret.
- **Slet:** en del-opskrift, der bruges, giver 409 "Guacamole bruges i Testbowl og Testtacos. Fjern den derfra først."
- **Indkøbslisten:** del-opskriften foldes ud. "1 portion" er hele del-opskriften lavet én gang til rettens portioner, så hver af dens ingredienser giver `mængde × gange × personer / rettens portioner` (del-opskriftens egne portioner bruges ikke). Basisvarer, ukendte, pakker, intervaller og rester virker som ellers, og "fra hvilke retter" viser kun retten. Ændringer i en del-opskrift slår igennem ved næste planændring eller "Opdater liste".

Indkøbslisten kan bruges på telefonen og computeren på http://localhost:8082/indkoebsliste.html (Indkøb i bundmenuen og "Lav indkøbsliste" på Tavlen). Den følger `design/v1b/indkoebsliste.html`.

- **Ugen:** "Uge 46 · 9.–15. november" øverst, ‹ og › skifter uge, og "Denne uge" kommer tilbage. Adressen er `indkoebsliste.html?uge=2026-11-09` som på Tavlen, og uden `?uge` vises ugen med i dag. "Lav indkøbsliste" på Tavlen og Ugeplan i bundmenuen går til samme uge.
- **Afdelinger** i butikkens rækkefølge (Frugt & grønt, Brød, …), og hver vare har navn, mængde og pakker ("800 g · 2 bakker", "3 fed", "1 pk.") og retterne, den kommer fra. En ukendt ingrediens siger "Fri tekst, ikke koblet til en vare", og en vare, planen nu skal bruge mere af, siger "Ændret – ugeplanen skal bruge mere nu".
- **Én rund knap pr. vare.** Vælgeren **I butikken / Derhjemme** bestemmer, om den betyder Købt eller Har vi, og huskes på telefonen. Derhjemme står der "Har vi" i knappen.
- **Klaret** står i bunden med "Købt af B" eller "Har vi · markeret af A" og **Flyt tilbage**. Er alt klaret, står der "Alt er klaret".
- **Trykket vises med det samme** og gemmes bagefter. Cirklen fyldes, og varen bliver stående knap et halvt sekund, før den flytter til Klaret (eller tilbage), så den næste vare ikke glider ind under fingeren. Et dobbelttryk krydser derfor kun én vare af. Fejler det, rulles det tilbage med en rolig besked (fx "Varen er ikke længere på listen."). Trykker man flere gange hurtigt på samme vare, sendes kun det seneste, når det forrige er gemt, og en hentning, der var på vej, ruller aldrig et tryk tilbage.
- **To på én gang:** listen hentes hvert 4. sekund med `?sinceRevision`, så den andens flueben kommer frem inden for få sekunder. Uændret liste giver 204 uden data. Pollingen holder pause, når fanen eller appen er skjult, og henter med det samme, når den vises igen.
- **Uden net** står der "Ingen forbindelse – flueben kan ikke gemmes lige nu", og knapperne og feltet er slået fra. Det gælder også, når serveren ikke svarer inden for 10 sekunder: et kald, der hænger, afbrydes, og en afkrydsning, der ikke fik svar, vises ikke som gemt. Listen prøver selv igen hvert 4. sekund og virker igen, så snart serveren svarer.
- **Tilføj vare** i bunden: skriv fx "køkkenrulle" og tryk +. Når der står noget i feltet, kan man vælge en afdeling (ellers Kolonial). Manuelle varer har et × til at slette dem.
- **Opdater liste** nederst henter ændringer i opskrifter og varer (afkrydsninger bliver stående).
- **Tom uge:** "Listen er tom" med et link til ugeplanen.
- Indkøb er nu et link i bundmenuen på alle sider (før "kommer snart").
- **Usynlige tegn** som nulbredde-mellemrum (U+200B), BOM og retningstegn fjernes nu fra al tekst, der sendes til API'et (`Texts`), så "Køkken\u200Brulle" bliver til "Køkkenrulle". ZWJ og variantvælgere bliver, så emoji som 👩‍💻 og ❤️ er hele.
- Logikken (afdelinger og Klaret, Købt/Har vi ud fra vælgeren, tekster, og hvordan tryk på vej holdes oven på polling) ligger i `js/shopping-list.js` og er testet (se "Tests"). Ugens datoer deles med Tavlen fra `js/week-plan.js`.

### Rettelser i opskriftsformularen

- **Slet opskrift** står nederst, når en gemt opskrift rettes. Den spørger først ("Det kan ikke fortrydes. Står retten på en ugeplan, bliver de dage tomme.") og går til opskrifterne bagefter, også hvis den allerede var slettet (404).
- **Skift** på en koblet ingrediens i "Sådan læser vi den" åbner vare-arket: vælg en anden vare, eller **Ikke en vare i kataloget** (linjen bliver ukendt). Er linjen fundet via et alias ("fløde" for Piskefløde), kan aliasset rettes med det samme med kontakten **Ret også »fløde« i kataloget** (slået til): det flyttes til den nye vare (det gamle slettes først) eller fjernes. Slået fra, eller når linjen er fundet på varens eget navn, gælder det kun denne opskrift.
- **Gemte varekoblinger vinder ved genåbning**, som trinkoblingerne: en skiftet vare og en fjernet kobling holder efter gem. Findes navnet i kataloget, viser en ukendt linje **Kobl til …**, så den kan kobles igen med ét tryk. Det gælder også en linje, der var ukendt, da opskriften blev gemt, og hvor varen er oprettet siden.
- `POST /api/recipes/parse` sender nu `matchedAliasId` og `matchedAlias` pr. ingrediens (null ved varens eget navn eller en ukendt vare).

## Fra trin 9

Indkøbslisten gemmes og findes i API'et (`ShoppingListService`). Den kan også prøves med `http/requests.http`.

- **Listen følger planen:** hver `PUT` og `DELETE` på en dag i ugeplanen genberegner ugens liste i samme transaktion og fletter den ind i den gemte liste pr. vare (ukendte ingredienser pr. navn uden hensyn til store og små bogstaver og mellemrum; nøglen regnes ud i Java og gemmes i `text_key`, så fx græske eller tyrkiske bogstaver ikke giver 409):
  - Varen skal stadig bruges: mængde, pakker, tekst, afdeling og retter opdateres, og **afkrydsningen bevares**.
  - Skal der købes flere pakker af en vare, der er krydset af (Har vi eller Købt), går den tilbage til OPEN med `needsRecheck: true` ("ændret"). Uden pakkestørrelse sammenlignes mængden, og kan intet sammenlignes ("3 fed"), tæller en ændret mængdetekst.
  - Varen skal ikke længere bruges: linjen slettes, også hvis den var krydset af.
  - **Manuelle linjer røres aldrig**, heller ikke når planen også skal bruge samme vare.
- **Ændringer i opskrifter og katalog** (og slettede opskrifter) slår først igennem ved næste planændring eller **`POST /api/weeks/{weekStart}/shopping-list/regenerate`** ("Opdater liste"), som svarer med hele listen.
- **`GET /api/weeks/{weekStart}/shopping-list?sinceRevision=n`** giver 204 uden indhold, hvis listen stadig har revision `n`, og ellers hele listen: `weekStart`, `revision` og `departments` (kun afdelinger med linjer, i husstandens rækkefølge, linjerne efter dansk alfabet). Hver linje har `id`, `source` (GENERATED eller MANUAL), `itemId`, `name`, `amountText`, `packages`, `packageLabel`, `recipeNames` ("Testgryde, Testsuppe"), `status`, `needsRecheck` og `updatedBy` (initialer). En uge uden liste giver en tom liste med revision 0, uden at noget oprettes.
- **`packageLabel`** er varens pakkeord fra kataloget ("dåse"), kun når linjen har pakker. Uden pakkeord er den null, og appen skriver selv fx "pk".
- **`PATCH /api/shopping-list-lines/{id}`** `{"status": "OPEN" | "HAVE" | "BOUGHT"}` svarer med linjen. Det seneste tryk vinder (ingen 409), `updatedBy` bliver den, der trykkede, og "ændret" forsvinder, fordi nogen har taget stilling til linjen.
- **`POST /api/weeks/{weekStart}/shopping-list/lines`** `{"text", "itemId", "departmentId"}` tilføjer en linje i hånden (201 med linjen). Der skal være en tekst (højst 150 tegn) eller en vare. Uden afdeling bruges varens, ellers Kolonial. Ugen og listen oprettes, hvis de ikke findes.
- **`DELETE /api/shopping-list-lines/{id}`** sletter en manuel linje (204). En genereret linje giver 409, fordi den kommer fra planen.
- **Revision** tælles op med 1 i samme transaktion ved hver ændring: en genberegning, der ændrer noget, en ny linje, en afkrydsning og en sletning. "Opdater liste" uden ændringer tæller ikke op.
- **To på én gang:** alt, der ændrer linjerne, låser først listen (og ved planændringer først ugen), så to afkrydsninger på forskellige linjer gemmes begge, og revisionen tælles aldrig forkert. Låserækkefølgen er altid uge, liste, linjer.
- **Fejl:** en linje fra en anden husstand (eller en, der lige er slettet af en genberegning) giver 404, en uge, der ikke starter mandag, 400, og en ukendt status, en vare eller afdeling fra en anden husstand eller en tom linje 400 ved feltet.
- En vare, der står på en indkøbsliste, kan ikke slettes i kataloget (409 "Varen bruges").
- Et absurd antal pakker (over 9.999.999, fx en pakkestørrelse på 0,001) giver `packages: null` og kun mængdeteksten i stedet for en fejl.
- **Enums i hele API'et** (status, enhed) skal stå præcis som navnet: `1`, `"2"` og `"HAVE "` giver 400 ved feltet i stedet for at blive læst som HAVE eller BOUGHT.
- **Databasetest:** `ShoppingListDatabaseTest` kører mod en rigtig PostgreSQL, når `RRHUB_TEST_DATABASE_URL` er sat (se "Tests"). Den tester bl.a., at en afkrydsning overlever en planændring, og at to samtidige afkrydsninger begge gemmes.

## Fra trin 8

Indkøbslisten kan beregnes ud fra ugeplanen (`ShoppingListCalculator`). Mængden pr. ingrediens er `amount × personer / portioner` (ved "3-4" den høje værdi), og restedage skalerer kildedagens ret op. Summen pr. vare regnes i g, ml eller stk, rundes til 3 decimaler og giver pakker ud fra pakkestørrelsen. PK tæller direkte som pakker, ord som "3 fed" vises som tekst og giver mindst 1 pakke, og blandede dele vises som "500 g + 2 stk". Basisvarer (også vand) kommer ikke med, ukendte ingredienser bliver fri tekst under Kolonial, og hver linje har de retter, den kommer fra.

## Fra trin 7b

Ugen kan planlægges på telefonen og computeren på http://localhost:8082/ugeplan.html (Ugeplan i bundmenuen og på forsiden).

- **Tavlen** viser ugen som syv felter, to og to, med søndag i fuld bredde (fire kolonner på computeren). Øverst står ugenummeret og datoerne ("9.–15. november"); året kommer med, når ugen ligger i et andet år.
- **Hvert felt** står på rettens farveflade med navnet i Newsreader. Har retten et billede, fylder det toppen af feltet. Billederne hentes med login, når feltet er tæt på skærmen, højst tre ad gangen, og uden billede (eller hvis det ikke kan hentes) er fladen forsiden.
- En dag med rester hedder "Rester fra mandag" med rettens navn under og har kildedagens farve, og kildedagen siger "rester tirsdag". En dag ude står som et roligt, tomt felt med "Ude", og en dag hjemme uden ret har "+ Vælg ret". Personer står kun, når dagen afviger fra husstandens standard ("Ovnbagt laks, 4 pers.").
- **‹ og ›** skifter uge, og "Denne uge" kommer tilbage. Adressen er `ugeplan.html?uge=2026-11-09`, så genindlæsning og tilbage-knappen bliver på ugen. En dato midt i ugen eller en ugyldig dato rettes til ugens mandag. Uden `?uge` vises ugen med i dag (lokal tid).
- **Tryk på en dag** åbner et ark med Hjemme/Ude, personer (1-20), "Rester fra …" og retterne med billeder: favoritter først, så resten, og et søgefelt. Kun gyldige kilder til rester vises (tidligere dage i ugen med en ret, ikke selv rester), med "Lasagne laves til 4 i stedet for 2". Arket åbner en dag ude som Hjemme med standardantal, klar til at vælge en ret.
- **Et tryk på en ret eller rester gemmer med det samme** og lukker arket. Hjemme/Ude, personer og "Fjern" (retten eller resterne) gemmes med **Gem**; × , Esc og et tryk ved siden af lukker uden at gemme. Mister en kildedag sin ret, står der fx "Tirsdag spiser rester af Lasagne og bliver tom." før man gemmer. Den valgte ret har et link til opskriften.
- **Kun de ændrede felter sendes** (`PUT` med fx kun `{"persons": 4}`, `DELETE` for Ude), og tavlen tegnes altid ud fra hele ugen i svaret. Serverens fejl vises i arket på dansk, fx når den anden lige har sat kildedagen til ude, og så hentes ugen igen.
- **To på én gang:** ugen hentes igen, når arket åbnes, og når man vender tilbage til appen eller fanen, så den andens ændringer kommer med. Der er ingen polling på ugeplanen (det er til indkøbslisten).
- **"Lav indkøbsliste"** kom med i trin 10 (se ovenfor).
- **Newsreader** er nu appens serif overalt (ugeplanen, opskrifterne og kogetilstanden) i stedet for Georgia. Den er selvhostet som woff2 (latin og latin-ext, opretstående med optisk størrelse og kursiv) med licensen i `fonts/OFL-Newsreader.txt`.
- Logikken (ugeregning, ugenummer, rester, feltets tekst og hvilke felter der sendes) ligger i `js/week-plan.js` og er testet (se "Tests").

## Fra trin 7a

Ugeplanen findes i API'et med reglerne for rester og standardantal personer. Den kan også prøves med `http/requests.http`.

- **`GET /api/weeks/{weekStart}`** (fx `/api/weeks/2026-11-09`) giver altid 7 dage, mandag til søndag, med dato, `home`, `persons`, `recipe` (`id`, `name`, `servings`, `imageVersion`), `leftoversFromDay`, `leftoverDays` og `totalPersons`, plus husstandens `defaultPersons`. En uge, der ikke er planlagt, giver 7 dage ude, uden at noget gemmes.
- **`PUT /api/weeks/{weekStart}/days/{dayOfWeek}`** sætter dagen til hjemme og **ændrer kun de felter, der sendes**, så to, der retter hver sit på samme dag, ikke sletter hinandens ændring:
  - Et felt, der ikke sendes, beholder dagens værdi. En ny dag får husstandens standardantal personer og intet valgt.
  - `{"persons": 3}` ændrer kun personer. Retten, resterne og restedagene fra dagen bliver, som de er.
  - `{"recipeId": 7}` sætter retten og fjerner rester. `{"leftoversFromDay": 1}` sætter rester og fjerner retten.
  - `{"recipeId": null}` fjerner retten, og `{"leftoversFromDay": null}` fjerner resterne. Dagen bliver tom (hjemme, intet valgt). `null` fjerner kun sit eget felt.
  - `{}` sætter en ny dag til hjemme uden at vælge noget og ændrer intet på en dag, der allerede er hjemme.
  - `"persons": null` og decimaltal (`2.5`) giver 400.
- Ugen oprettes, første gang en dag gemmes. **`DELETE`** på samme adresse sætter dagen til ude. Alle tre svarer med hele ugen, fordi én ændring kan tømme andre dage.
- **Rester** kan kun være fra en tidligere dag i samme uge, som selv har en ret og ikke er rester. Mandag kan derfor aldrig være rester (søndag til mandag i ugen efter er ikke med i v1). Kildedagen får `leftoverDays` og `totalPersons` = egne personer plus restedagenes, som retten og senere indkøbslisten skaleres efter. Mister kildedagen sin ret, bliver den selv rester eller sættes til ude, bliver restedagene tomme (hjemme, intet valgt). Får den bare en anden ret, spiser restedagene af den nye.
- **Decimaltal** i heltalsfelter (fx `"servings": 2.5` på en opskrift) giver nu 400 i hele API'et i stedet for at blive afrundet.
- **Fejl** giver 400 med en dansk besked ved feltet: en uge, der ikke starter mandag (`weekStart`), en dag uden for 1-7, personer uden for 1-20, en ret fra en anden husstand (`recipeId`), både ret og rester, eller rester fra en dag, der ikke må være kilde (`leftoversFromDay`).
- **To på én gang:** hver ændring låser ugen, så den sidste vinder pr. felt, og reglerne for rester brydes aldrig. Slettes en ret, mens den sættes på en dag, venter den ene på den anden: enten gemmes dagen først og bliver tom ved sletningen, eller også giver `PUT` 400 "Retten findes ikke.".
- **En opskrift kan slettes**, selv om den står i en ugeplan. Dagen bliver tom, og restedage fra den bliver også tomme.
- Indkøbslisten genberegnes ved hver ændring fra trin 9.

## Fra trin 6g

En hel opskriftstekst, fx fra TikTok, kan sættes ind i ét felt, og appen deler den selv op.

- **"Indsæt hele teksten"** står øverst på en ny opskrift (ikke når man retter en). Den åbner et felt, hvor hele teksten sættes ind, og **Del teksten op** udfylder navn, portioner, ingredienser, fremgangsmåde og tips. Har felterne allerede indhold, spørges der først. Bagefter læses opskriften som altid, så "Sådan læser vi den" viser resultatet, og alt kan rettes i felterne.
- **Opdelingen** (`POST /api/recipes/split`) springer intro over, finder navnet på en linje med STORE BOGSTAVER eller "NAVN – 4 personer" og portioner i "3 personer | 40 minutter" eller "Serves 4". Ingredienserne findes efter en overskrift som "Du skal bruge" eller "Ingredients", eller som en blok af korte linjer. Trin kan være nummererede eller afsnit, og teksten efter det sidste nummererede trin bliver tips. Hashtags og @-navne fjernes, og det samme gør "-"-punkter. Reglerne står i `docs/plan-v1.md` (regel 12-17).
- **Uden navn** i teksten får navnefeltet fokus med beskeden "Teksten har intet navn. Skriv rettens navn her."
- **Intro-linjerne**, der er sprunget over, kan foldes ud under beskeden, så man kan se, at intet vigtigt er tabt. "Indsæt en anden tekst" åbner feltet igen.
- Parseren kender nu også "tbsps", "tsps", "cloves" (= fed, kun med et ord efter), "kviste", "rulle" og "plade". Linjer, der er almindelige i TikTok-tekster, læses bedre: "Salt og friskkværnet peber" bliver to ingredienser, "Saften fra ½ citron" giver ½ citron med noten "saft", "1 æggeblomme til pensling" får noten "til pensling", "Kartofler, 1 kg" giver 1 kg, og "1 stort løg" kobles til Løg.
- Afslutninger som "Velbekomme!" fjernes, intro som "GEM DEN TIL SENERE 🔥" bliver aldrig navnet, og et navn i almindelig skrift lige over "Ingredienser:" bruges. Mens teksten deles op, er felterne låst, og en ny tekst nulstiller portioner og rettede trinkoblinger.
- Ingen AI: det er faste regler, og en tekst med en helt anden opbygning kan give en opdeling, der skal rettes i felterne.

## Fra trin 6f

En opskrift kan laves fra start til slut i kogetilstanden: ét trin ad gangen i fuld skærm, og skærmen holdes tændt, hvis browseren kan.

- **▶ Start** står i bunden af en opskrift med trin (ikke på en opskrift uden trin). Den åbner "Find frem" med alle ingredienser og portionsvælgeren, og **Start** går til trin 1.
- **Hvert trin** står stort med de skalerede mængder i fed og "Til dette trin" (de ingredienser, der er koblet til trinnet) nedenunder. Et trin uden ingredienser siger "Ingen nye ingredienser i dette trin." Stregen øverst viser, hvor langt man er.
- **Skift trin** med Næste og Tilbage i bunden, ved at swipe til siden (mindst 60 px og tydeligt vandret, så lodret scroll ikke skifter trin) eller med ← og → på computeren. Tilbage hedder "Oversigt" på trin 1. På sidste trin hedder Næste "Til tips", eller "Færdig", hvis retten ikke har tips. Tips står for sig, og til sidst kommer "Velbekomme" med "Tilbage til opskriften" og "Se trinene igen".
- **Portionerne** er de samme som på opskriften begge veje og kan rettes undervejs fra "4 pers." øverst til højre. Alle mængder følger med med det samme.
- **Telefonens tilbage-knap** går et trin tilbage, og × eller Esc går tilbage til opskriften. Adressen er `opskrift.html?id=N#koge`, `#koge-trin-3`, `#koge-tips` eller `#koge-velbekomme`, så en genindlæsning bliver på samme trin. Et trinnummer, der ikke findes, giver det nærmeste trin.
- **Skærmen holdes tændt** med Screen Wake Lock, mens man laver mad ("Skærmen holdes tændt" står øverst). Låsen hentes igen, når man vender tilbage til appen, og slippes ved "Velbekomme" og når man forlader kogetilstanden. Kan browseren ikke, står der en rolig note på "Find frem", og der vises aldrig en fejl undervejs. Kræver HTTPS (eller localhost).
- Skærmlæsere får hvert trinskift læst op ("Trin 3 af 5. …"), og fokus bliver på knappen, man trykkede på. Med "reducer bevægelse" skifter trinene uden at glide.
- Timere kom i trin 10b (se ovenfor). Oplæsning er v2.
- Logikken (trinenes tekst og ingredienser, navigation, knappernes tekst, adressen og swipe) ligger i `js/recipe-steps.js` og er testet (se "Tests"). Opskriften og kogetilstanden bruger den samme kode til de fede mængder.

## Fra trin 6e

En ret kan få et billede fra telefonen eller computeren, og det vises på retten og i listen.

- **På retten** (`opskrift.html?id=N`) uden billede står der en kameraknap øverst til højre ved siden af "Rediger". Den åbner kameraet på telefonen (på computeren en filvælger). Billedet vises med det samme og gemmes. Med billede står det øverst, og navnet flytter ned under det, som i designet.
- **I formularen** står feltet "Billede (valgfrit)" under linket til kilden: "Tag billede" og "Vælg billede", eller "Erstat" og "Fjern", når retten har et billede. På en gemt opskrift gemmes billedet med det samme. "Erstat" og "Fjern" spørger først. På en ny opskrift vises billedet kun, til man trykker "Gem opskrift": så oprettes opskriften, og billedet sendes lige efter. Fejler billedet, er opskriften stadig gemt; formularen skifter til "Rediger opskrift", og "Gem opskrift" prøver billedet igen.
- **I listen** står billedet øverst på kortet og navnet under det på rettens farve. Billederne hentes først, når kortet er tæt på skærmen, og højst tre ad gangen. Uden billede, eller hvis det ikke kan hentes, er kortet farvefladen som før.
- **Browseren gør billedet klar**, før det sendes: den længste side bliver højst 1200 px, og det gemmes som JPEG med kvalitet 0,8 (0,7, 0,6 eller 0,5, hvis filen ellers er over 900 KB). Et telefonbillede på 4032x3024 bliver 1200x900 og typisk 100-300 KB. Canvas tager hverken EXIF eller GPS med, og et billede taget på højkant vender rigtigt, fordi browseren drejer det efter EXIF-orienteringen. Kan billedet ikke blive lille nok, eller kan browseren ikke læse det, vises en dansk besked i stedet for at sende.
- Serverens beskeder (413, 415, 400) vises ved billedet. Svarer serveren 503 (den omkoder andre billeder), prøver browseren selv én gang mere efter `Retry-After`.
- Billedet hentes med login (`fetch` med token) og `?v=imageVersion` og vises som et blob-URL, der frigives, når billedet skiftes, eller siden lukkes. Service workeren (trin 12) cacher aldrig `/api/`, så billedet ligger aldrig i en cache.
- Opskriftslisten og ugeplanen henter den lille udgave (`?size=thumb`, højst 480 px, JPEG 0,75; typisk en sjettedel af det store), højst seks ad gangen. Det store billede bruges kun på opskriften og i formularen. Billederne gemmes også i Cache Storage under `rrhub-img-<Clerk-bruger-id>` (højst 150 små og 30 store, aldrig i localStorage) og vises derfra med det samme, uden at vente på Clerk og token. Opskriften viser det store billede derfra, ellers det lille fra listen som pladsholder, til det store er hentet. Uden kendt bruger røres cachen ikke. `js/clerk.js` sletter den sammen med de gemte data: ved log ud (før Clerk logger ud), ved 401/403, når en anden bruger logger ind, og når Clerk siger, at der ingen session er. Browserens egen HTTP-cache (`only-if-cached`) blev fravalgt: om WebKit genbruger et svar på en request med Authorization til en request uden, er usikkert, og den kan ikke tømmes ved log ud.
- Hjælperne (størrelse, kvalitet, adresse, ventetid og begrænsning på tre samtidige kald) ligger i `js/recipe-image.js` og er testet (se "Tests").

## Fra trin 6d

- `PUT /api/recipes/{id}/image` (multipart, feltet `image`) gemmer eller erstatter billedet og svarer `{imageVersion}`. `GET` på samme adresse giver billedet som `image/jpeg`, og `DELETE` fjerner det (204). Et fremmed id, eller en ret uden billede, giver 404. Eksempler står i `http/requests.http`.
- **Serveren stoler ikke på browseren.** Filnavn og Content-Type bruges aldrig. Filen må højst fylde 1 MB (413), skal være en JPEG, som Java kan læse (ellers 415, fx en PNG eller tekst med `.jpg`), og må højst være 1600 px på hver led (400). Størrelsen læses fra JPEG-headeren, før billedet pakkes ud, så en lille fil, der påstår at være kæmpestor, aldrig fylder hukommelsen op.
- Filer, der ville koste urimelig meget CPU at afkode (fx en progressiv JPEG med hundredvis af scans), afvises med 415, før de afkodes. Højst to billeder omkodes på én gang; ellers svarer serveren 503 "prøv igen om lidt" efter 5 sekunder. Et fremmed id giver 404, før billedet afkodes, og omkodningen holder ingen databaseforbindelse.
- Billedet gemmes altid som en ny JPEG (kvalitet 0,85), som serveren selv har skrevet. EXIF, GPS, kommentarer og data efter billedet forsvinder derfor. CMYK-billeder bliver til almindelige farvebilleder. Bliver den nye fil over 1 MB (meget detaljerede billeder), giver det 413 med en egen besked.
- `GET` med `?v=` lig opskriftens `imageVersion` må caches privat i et år. Uden `v` eller med en gammel får svaret `private, no-cache`. Svaret har altid `X-Content-Type-Options: nosniff`, og fejl kommer som JSON, også når browseren beder om et billede.
- `GET ...?v=...&size=thumb` giver den lille udgave med samme adgang og cache-regler. Den laves ved første forespørgsel og huskes i hukommelsen (LRU, højst 64, nøglet på opskrift og billedversion; ingen tabel). Højst to skaleres ad gangen, ellers 503 efter fem sekunder. Anden `size` giver 400.
- `imageVersion` står i listen og på opskriften (null uden billede).
- Billedet ligger i sin egen tabel (`recipe_image`), slettes sammen med retten og hentes aldrig, når opskrifter listes.
- Testbillederne laves i koden (farveforløb), så der er ingen rigtige fotos i repoet.

## Fra trin 6c

Opskrifter kan tastes ind og rettes, og det kan rettes, hvilket trin en ingrediens hører til.

- **Ret koblinger til trin** i forhåndsvisningen: hvert trin viser sine ingredienser som chips. × fjerner en ingrediens fra trinnet. "+ Tilføj" åbner en vælger under trinnet med ingredienser uden trin først og så dem fra et andet trin (med "· trin 3"). En ingrediens hører til højst ét trin, så et valg fra et andet trin flytter den. En forkert kobling rettes altså med to tryk: × eller "+ Tilføj" og et valg. Escape lukker vælgeren.
- Rettelserne huskes, når teksten tolkes igen, så længe ingrediensens linje (og gruppe) og trinnets tekst er de samme. Rettes linjen eller trinnets tekst, gælder den automatiske kobling igen for den ingrediens. Kommer præcis samme tekst tilbage, gælder rettelsen igen.
- Kendt grænse: ens linjer (eller ens trin) skelnes ved deres nummer. Indsættes en ens linje eller et ens trin over, eller slettes det første af to ens, kan en rettelse flytte til den anden.
- Når en gemt opskrift rettes, beholdes de gemte koblinger (ikke parserens nye bud) på samme måde. Der er ingen ændring i databasen eller API'et: formularen sammenligner den første tolkning med den gemte opskrift.
- En ingrediens, der er koblet til et trin uden at blive nævnt, står i listen under trinnet på opskriften.

Fra trin 6b:

- **Ny opskrift** fra knappen i bunden af http://localhost:8082/opskrifter.html, eller **Rediger** øverst på en opskrift. Begge åbner `opskrift-formular.html` (med `?id=N`, når en opskrift rettes).
- Formularen har navn, portioner, link til kilden og tre tekstfelter: ingredienser, fremgangsmåde og tips. Skrives "| 4 personer" til sidst i navnet, udfyldes portioner, og navnet gemmes uden den del.
- **Vis tolkning** (eller når ingredienser eller fremgangsmåde mister fokus) viser, hvordan opskriften bliver læst: grupper, mængder, katalognavnet ("= Sojasauce"), omregnede enheder, basisvarer, dele af en "+"-linje samlet, og hvilke ingredienser der hører til hvert trin. Koblingen til trin kan rettes (se ovenfor).
- **Ukendte varer** er markeret med orange. "Vælg vare" kobler dem til en vare i kataloget og gemmer navnet som alias, så de kobles af sig selv næste gang. "Opret vare" opretter en ny vare (navn, afdeling, enhed og basisvare). Begge kan også springes over: så gemmes linjen som fri tekst. Bruges navnet allerede (409), vises serverens besked i arket.
- **Gem opskrift** sender det, forhåndsvisningen viser, og åbner opskriften bagefter. Knappen er slået fra, mens der gemmes, så et dobbelttryk ikke giver to opskrifter. Er teksten ændret siden sidste tolkning, tolkes den igen først.
- Fejl fra serveren vises ved det rigtige felt, og fejl på en linje (`ingredients[3].name`, `steps[1].text`) ved linjen eller trinnet i forhåndsvisningen. En linje uden navn ("1 cup") stoppes, før der gemmes.
- Når en opskrift rettes, genskabes tekstfelterne fra den gemte opskrift: grupper som "Navn:", nummererede trin og noterne som tips.
- Serveren fjerner kontroltegn (fx NUL) fra al tekst i opskrifter og varer, så de ikke længere giver en misvisende 409.
- Formularens logik ligger i `js/recipe-text.js` og er testet (se "Tests").

## Trin 6a: opskrifter i frontend

Opskrifterne kan ses på telefonen og computeren.

- **Listen** på http://localhost:8082/opskrifter.html (link fra forsiden): et kort pr. ret i rettens farveflade (id % 6) med navnet i serif og antal personer. Søgefeltet søger, mens man skriver, og "Favoritter" viser kun favoritterne. Hjertet på kortet gør en ret til favorit med det samme og ruller tilbage, hvis det ikke kunne gemmes.
- **Opskriften** på `opskrift.html?id=N`: farvefladen med navnet stort, "Fra example.com" som link til kilden (kun http/https), "1 vare skal tjekkes" ved ukendte varer, og en portionsvælger fra 1 til 50. Alle mængder skaleres med det samme, både i ingredienslisten og med fed i trinene ("2–3 gulerødder" bliver "4–6" til 8 personer og "½–¾" til 1). Valget huskes, mens fanen er åben.
- Ingredienserne står i grupper med mængden i sin egen kolonne. Ukendte varer er markeret "ukendt vare".
- Hvert trin viser sine egne mængder med fed i teksten. Koblede ingredienser, som teksten ikke nævner, står i en kort liste under trinnet, så man ikke skal scrolle tilbage. Tal i teksten, fx tider og grader, ændres ikke.
- Tips står til sidst i rettens farve, med de linjeskift, de er skrevet med.
- På computeren står ingredienserne til venstre og følger med ned, mens trinene står til højre.
- Bundmenuen har Opskrifter. Ugeplan og Indkøb står som "kommer snart". Knappen "Sæt på ugeplanen" er udeladt, indtil ugeplanen findes.
- Visningsregler for tal ligger i `js/amount.js` og er testet (se "Tests").

## Trin 5: opskrifter i backend

API'et prøves med `http/requests.http` (se "Login" øverst i filen for at få et token).

- **Skemaet er ændret** (tabellerne `recipe`, `recipe_step` og `recipe_ingredient`), så den lokale database skal nulstilles: `docker compose down -v` og `docker compose up --build`. Seed-dataene lægger to opdigtede opskrifter ind. (Det gjaldt, før dev-databasen fik rigtige data. Nu kommer skemaændringer som migrationer, se "Ændringer i databasen".)
- `POST /api/recipes/parse` tolker de tre felter fra formularen (titel, ingredienser og fremgangsmåde) og giver forhåndsvisningen med grupper, mængder, varer, trin, tips og automatisk kobling til trin. Intet gemmes. Titlen sendes tilbage uændret, og "| 4 personer" klares senere i frontend.
- `GET /api/recipes?q=&favorite=` giver husstandens opskrifter sorteret efter navn, med antal ukendte varer (`unknownCount`).
- `GET /api/recipes/{id}` giver hele opskriften: ingredienser med gruppe, interval (`amountMin`), enhed eller ord ("fed", "bundt"), vare og trin (`stepIndexes`, se "Samme ingrediens ved flere trin"), og trin med de koblede ingredienser og hvor teksten nævner dem (`mentions`, til fede mængder). Ordene findes med samme regel som koblingen, også via varens andre navne ("fløden" for Piskefløde).
- `POST /api/recipes` og `PUT /api/recipes/{id}` gemmer en opskrift med trin og ingredienser. PUT erstatter alle trin og ingredienser på én gang. Ukendte varer (uden `itemId`) er tilladt.
- `PATCH /api/recipes/{id}/favorite` og `DELETE /api/recipes/{id}`.
- Fejl giver 400 med en besked pr. felt, fx `ingredients[3].stepIndexes`, når trinnet ikke findes, eller `sourceUrl`, når linket ikke starter med http:// eller https://. En opskrift fra en anden husstand giver 404, og en vare fra en anden husstand giver 400.
- En vare, der bruges i en opskrift, kan ikke slettes (409 "Varen bruges og kan ikke slettes.").
- Retter to personer den samme opskrift på samme tid, venter den ene på den anden, og den sidste vinder.

## Trin 4b: trinparser og kobling

- Trinparseren (`dk.rrhub.madplan.parse.StepParser`) deler fremgangsmåden efter regel 8-10 i planen: ét trin pr. linje uden nummerering, Live Text-linjer sættes sammen, tips flyttes til noter, hashtags fjernes, og °F omregnes til °C ("350°F" bliver "175 °C").
- `StepLinker` kobler hver ingrediens til det første trin, der nævner den (også i bøjet form og via katalogets aliasser: "agurken", "fløden"), eller som tydeligt nævner dens gruppe ("til saucen", "dressingen") (regel 11). `IngredientMentions` finder de samme ord i teksten, så de kan vises med fed. På fem opdigtede testopskrifter rammer koblingen 63 af 68 ingredienser uden fejlkoblinger.
- `RecipeParseService` samler ingredienser, trin, noter og kobling til forhåndsvisningen (`POST /api/recipes/parse` fra trin 5).

## Trin 4a: ingrediensparser

- Ingrediensparseren (`dk.rrhub.madplan.parse.IngredientParser`) tolker et ingrediensfelt efter regel 1-7 i planen: grupper, Live Text, "+", mængder og intervaller, enheder (også pakkeord og amerikanske enheder), navn og note, og matcher navnet mod varer og aliasser. Den har ingen side eller endpoint endnu og bruges først fra opskriftsformularen i trin 6b.

## Trin 3: varekatalog

- Varekataloget på http://localhost:8082/varer.html (link fra forsiden). Varerne står grupperet efter afdeling, og der kan søges i navnene.
- Tryk på en vare for at rette navn, afdeling, enhed, pakkestørrelse, pakkeord ("pose", "dåse"), basisvare og andre navne (aliasser). "Ny vare" i bunden opretter en vare. En vare kan slettes, og dens aliasser slettes med.
- Under "Afdelinger" flyttes afdelingerne op og ned. Rækkefølgen gemmes med det samme og bruges senere på indkøbslisten.
- Enheder: g, kg, ml, dl, l, spsk, tsk, stk og pakke. Omregning inden for samme slags (fx dl til l) ligger i `Unit.java` og bruges først i trin 8.
- Vand findes altid som basisvare under Kolonial. Lokalt lægger `database/seed-dev.sql` en håndfuld opdigtede varer ind.
- API: `GET /api/departments`, `PUT /api/departments/order`, `GET/POST /api/items`, `GET/PUT/DELETE /api/items/{id}`, `POST /api/items/{id}/aliases` og `DELETE /api/items/{id}/aliases/{aliasId}` (se `http/requests.http`). Et navn eller alias, der findes i forvejen, giver 409, og en vare fra en anden husstand giver 404.

## Trin 2: login og husstand

- Appen og databasen starter med `docker compose up --build`.
- Login via Clerk på http://localhost:8082. Uden login sendes man til `/login.html`.
- Forsiden viser "Hej A – RRhub kommer snart" og en log ud-knap. En bruger, der ikke er på `HOUSEHOLD_MEMBERS`, ser "Din bruger har ikke adgang til denne husstand".
- Ved opstart lægges medlemmerne fra `HOUSEHOLD_MEMBERS` ind i tabellen `app_user` med deres initialer.
- `GET /api/health` og `GET /api/clerk-config` kræver ikke login. `GET /api/me` svarer med initialer, husstandens navn og standardantal personer (se `http/requests.http`). Resten af `/api` kræver login som medlem.
