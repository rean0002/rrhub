# Madplan v1: datamodel og byggeplan

Udkast 4. november 2026. Godkendes før der skrives kode.

## Beslutninger (4. nov. 2026)

| Spørgsmål | Beslutning |
|---|---|
| Hosting | Lille VPS (fx Hetzner), Docker Compose, Caddy til HTTPS, natlig krypteret `pg_dump`-backup væk fra serveren |
| Repo | Offentligt. Ingen rigtige navne, opskrifter eller persondata i kode, seed-data eller commits |
| Måltider | Kun aftensmad. `meal_type` er med i modellen, så frokost senere kun kræver en migration |
| Rester | En dag kan være "rester fra <dag>" i samme uge. Den giver ingen varer, og kildedagens ret skaleres op |

Tilpasset til mockups (4. nov. 2026):

- Ukendte ingredienser må gemmes og kommer på listen som fri tekst.
- Seneste tryk vinder ved afkrydsning af samme vare.
- Uden net vises kun "Ingen forbindelse".
- Hver indkøbslinje viser, hvilke retter den kommer fra.

## Grundvalg

- Pakker: `dk.rrhub.core` (login, husstand) og `dk.rrhub.madplan`.
- Lokale porte: db 5434, app 8082 (kan køre ved siden af billetsystem).
- Indtil første deploy redigeres kun `database/schema.sql`. Fra deploy og frem kræver hver ændring en migration.
- `.gitignore` skal have `backups/` (trin 1).
- Opsætningen genbruger billetsystem-fase1: ClerkConfig (iss/azp-tjek), stateless SecurityConfig, unit tests uden database.

## 1. Datamodel

```
household        id SERIAL PK, name VARCHAR(100) NOT NULL
                 -- schema.sql indsætter én række ('Husstand')

app_user         id SERIAL PK, household_id FK NOT NULL,
                 clerk_user_id VARCHAR(64) NOT NULL UNIQUE, created_at TIMESTAMPTZ

department       id SERIAL PK, household_id FK NOT NULL, name VARCHAR(50) NOT NULL,
                 sort_order SMALLINT NOT NULL, UNIQUE(household_id, name)
                 -- schema.sql indsætter de 7 Netto-afdelinger

item             id SERIAL PK, household_id FK NOT NULL, name VARCHAR(100) NOT NULL,
                 department_id FK NOT NULL, unit VARCHAR(5) NOT NULL (pakkens enhed),
                 package_size NUMERIC(10,3) NULL CHECK (>0), is_staple BOOLEAN NOT NULL DEFAULT false,
                 UNIQUE INDEX (household_id, lower(name))

item_alias       id SERIAL PK, household_id FK NOT NULL, alias VARCHAR(100) NOT NULL,
                 item_id FK ON DELETE CASCADE, UNIQUE INDEX (household_id, lower(alias))

recipe           id SERIAL PK, household_id FK NOT NULL, name VARCHAR(150) NOT NULL,
                 servings SMALLINT NOT NULL CHECK (1..50), instructions TEXT,
                 source_url VARCHAR(500) CHECK (source_url ~ '^https?://'),
                 is_favorite BOOLEAN NOT NULL DEFAULT false, created_at, updated_at

recipe_ingredient id SERIAL PK, recipe_id FK ON DELETE CASCADE, position SMALLINT NOT NULL,
                 raw_text VARCHAR(200) NOT NULL, name VARCHAR(100) NOT NULL (tolket navn),
                 item_id FK NULL (RESTRICT)   -- NULL = ukendt vare, kan kobles senere
                 amount NUMERIC(10,3) NULL CHECK (>0), unit VARCHAR(5) NULL,
                 note VARCHAR(100), CHECK ((amount IS NULL) = (unit IS NULL))

week_plan        id SERIAL PK, household_id FK NOT NULL, week_start DATE NOT NULL
                 CHECK (EXTRACT(ISODOW FROM week_start) = 1), UNIQUE(household_id, week_start)

plan_meal        id SERIAL PK, week_plan_id FK ON DELETE CASCADE,
                 day_of_week SMALLINT NOT NULL CHECK (1..7),
                 meal_type VARCHAR(10) NOT NULL DEFAULT 'DINNER' CHECK (meal_type IN ('DINNER')),
                 persons SMALLINT NOT NULL CHECK (1..20),
                 recipe_id FK NULL ON DELETE SET NULL,
                 leftovers_from_id FK plan_meal(id) NULL ON DELETE SET NULL,
                 CHECK (recipe_id IS NULL OR leftovers_from_id IS NULL),
                 CHECK (leftovers_from_id <> id),
                 UNIQUE(week_plan_id, day_of_week, meal_type)

shopping_list    id SERIAL PK, week_plan_id FK UNIQUE ON DELETE CASCADE,
                 revision BIGINT NOT NULL DEFAULT 0, generated_at TIMESTAMPTZ

shopping_list_line id SERIAL PK, shopping_list_id FK ON DELETE CASCADE,
                 source VARCHAR(10) CHECK IN ('GENERATED','MANUAL'),
                 item_id FK NULL, text VARCHAR(150) NULL, department_id FK NULL,
                 needed_amount NUMERIC(10,3) NULL, needed_unit VARCHAR(5) NULL, packages INTEGER NULL,
                 amount_text VARCHAR(100) NULL,   -- fx "500 g + 2 stk"
                 recipe_names VARCHAR(300) NULL,  -- fx "Lasagne, Linsedal" (hvilke retter varen kommer fra)
                 status VARCHAR(10) NOT NULL DEFAULT 'OPEN' CHECK IN ('OPEN','HAVE','BOUGHT'),
                 needs_recheck BOOLEAN NOT NULL DEFAULT false,
                 updated_at TIMESTAMPTZ, updated_by FK app_user NULL,
                 CHECK (item_id IS NOT NULL OR text IS NOT NULL),
                 UNIQUE INDEX (shopping_list_id, item_id) WHERE source='GENERATED' AND item_id IS NOT NULL,
                 UNIQUE INDEX (shopping_list_id, lower(text)) WHERE source='GENERATED' AND item_id IS NULL
                 -- genererede linjer uden vare = ukendte ingredienser, lagt under Kolonial
```

**Enheder** (CHECK i databasen og Java-enum med dimension og faktor):

- Masse: `G`=1, `KG`=1000
- Volumen (ml som base): `ML`=1, `DL`=100, `L`=1000, `SPSK`=15, `TSK`=5
- Antal: `STK`
- Pakke: `PK` (dåse, pose, bundt) tæller direkte som hele pakker

### Begrundelser

- **Husstand:** `household_id` på rodtabellerne, og alle opslag hedder `findByIdAndHouseholdId`. Det forhindrer, at man henter andres data ved at ændre et id i URL'en (OWASP A01). Medlemmer kommer fra `.env` (`HOUSEHOLD_MEMBER_IDS=user_xxx,user_yyy`) og indsættes ved opstart. Ingen rigtige id'er i repoet.
- **Måltid:** `meal_type` har kun 'DINNER' nu. Personer ligger pr. måltid. "Hjemme" betyder, at der findes en `plan_meal` for dagen.
- **Ugedag:** `day_of_week` (1-7) i stedet for en dato, så en dag ikke kan ligge uden for ugen.
- **Rester:** `leftovers_from_id` peger på en tidligere dag i samme uge, som selv har en ret og ikke er rester. Kildedagen skaleres med `(egne personer + personer på restedage) / servings`. Slettes kildedagen, bliver restedagen tom.
- **Mængder:** `NUMERIC` og `BigDecimal`, aldrig double. Mængden gemmes som skrevet og konverteres først ved summering.
- **Pris:** venter til v2 (én migration: `package_price_ore INTEGER`).
- **item_alias:** har man én gang koblet "fløde" til "Piskefløde 38%", matcher det automatisk næste gang.
- **Slettede opskrifter:** `recipe_id ON DELETE SET NULL` i gamle ugeplaner. Til v2 bliver det måske en `archived`-kolonne.

### Tre regler

1. **Planen ændres efter afkrydsning:** listen genberegnes på serveren ved hver planændring og slås sammen med den gamle liste pr. vare.
   - Varen findes stadig: mængde og pakker opdateres, og status bevares. Stiger antal pakker på en afkrydset linje, går den tilbage til OPEN og markeres "ændret".
   - Varen er ikke længere nødvendig: linjen slettes.
   - Manuelle linjer røres aldrig.
   - Ændringer i opskrifter eller katalog slår igennem ved næste planændring eller med "Opdater liste".
2. **Ukendte ingredienser:** parseren deler hver linje i mængde, enhed og navn.
   - Mængde: "2", "1,5", "1/2", "½". Ved "2-3" tages den høje værdi.
   - Enhed: synonymer oversættes (gram, liter, dåse, pose ...). Mængde uden enhed giver `STK`. Ingen mængde ("salt") giver mængde og enhed NULL.
   - Navnet slås op i varer og derefter aliasser. Uden match markeres linjen som ukendt med to valg: "Vælg vare" (gemmer alias) eller "Opret vare".
   - En opskrift **kan godt gemmes** med ukendte linjer (`item_id` NULL), så indtastning går hurtigt. På indkøbslisten bliver de fri tekst under Kolonial. Ens navne lægges sammen, hvis enheden er den samme. Ellers vises de som tekst ("2 dl + 1 stk"). Opskriften viser "1 skal tjekkes", indtil linjen er koblet.
3. **Antal pakker:**
   - Mængde pr. linje = `amount × personer / servings`.
   - Summen pr. vare regnes i basisenhed, rundes til 3 decimaler, og `packages = ceil(sum / package_size)`.
   - `PK`-mængder lægges direkte til pakker.
   - Dele, der ikke kan konverteres, vises som tekst ("500 g + 2 stk") og giver mindst 1 pakke.
   - Uden pakkestørrelse vises kun den summerede mængde.
   - Basisvarer kommer aldrig automatisk på listen.

### Samtidige ændringer

- Hver afkrydsning er sin egen PATCH på én linje, der sætter én status. To personer, der krydser forskellige varer af, kan derfor aldrig overskrive hinanden.
- Trykker begge på **samme** vare, vinder det seneste tryk. Der er ingen version-kolonne og ingen 409. Den anden ser resultatet ved næste polling.
- `updated_by` gemmes, så UI'et kan vise "Købt af B".
- `shopping_list.revision` tælles op i samme transaktion ved hver ændring (`UPDATE ... SET revision = revision + 1`, som også låser rækken).
- Uden net vises "Ingen forbindelse", og knapperne er slået fra. Afkrydsning uden net kommer senere.
- Klienten poller hvert 4. sekund med `?sinceRevision=n`. Er listen uændret, kommer der 204. Ellers sendes hele listen.
- Polling holder pause, når fanen er skjult.

## 2. REST-endpoints

Alle kræver Clerk-token og husstandsmedlemskab, undtagen `/api/clerk-config`.

- `GET /api/clerk-config`, `GET /api/me`
- `GET /api/departments`, `PUT /api/departments/order` `{ids:[...]}`
- `GET /api/items?q=`, `POST /api/items`, `PUT /api/items/{id}`, `DELETE /api/items/{id}` (409 hvis den bruges)
- `POST /api/ingredients/parse` `{text}` → `[{raw, amount, unit, name, itemId|null, itemName|null}]`
- `POST /api/items/{id}/aliases` `{alias}`
- `GET /api/recipes?q=&favorite=`, `GET /api/recipes/{id}`, `POST /api/recipes`, `PUT /api/recipes/{id}`, `PATCH /api/recipes/{id}/favorite`, `DELETE /api/recipes/{id}`
- `GET /api/weeks/{weekStart}` (tomt skelet, hvis ugen ikke findes)
- `PUT /api/weeks/{weekStart}/days/{dayOfWeek}` `{persons, recipeId|null, leftoversFromDay|null}` og `DELETE` samme sti (ikke hjemme). Begge genberegner listen.
- `GET /api/weeks/{weekStart}/shopping-list?sinceRevision=n` → 204 eller hele listen grupperet pr. afdeling
- `POST /api/weeks/{weekStart}/shopping-list/regenerate`
- `POST /api/weeks/{weekStart}/shopping-list/lines` `{text, itemId?, departmentId?}`
- `PATCH /api/shopping-list-lines/{id}` `{status}` → 200 (seneste tryk vinder)
- `DELETE /api/shopping-list-lines/{id}` (kun manuelle linjer)

## 3. Byggeplan

Ét trin ad gangen. Hvert trin svarer til ½-1 aftens arbejde.

| # | Trin | Agent | Færdig når |
|---|---|---|---|
| 0 | Skitser af ugeplan, opskrift og indkøbsliste | designer | Du har godkendt de tre skærme |
| 1 | Skelet: pom.xml, Dockerfile, compose, `.env.example`, `.gitignore`, schema.sql med household, app_user og department | developer | `docker compose up --build` starter, og skemaet valideres |
| 2 | Login og husstand: Clerk-genbrug, medlemsliste fra `.env`, login-side, `/api/me` | developer → code-reviewer | I kan begge logge ind, og en tredje bruger får 403 |
| 3 | Varekatalog: afdelinger og varer, side til opret/ret og afdelingsrækkefølge | developer | Varer kan oprettes og rettes på mobilen |
| 4 | Ingrediensparser med unit tests og alias-match | developer → qa-tester | "2 dl fløde", "1/2 tsk salt", "1,5 kg kartofler", "2 løg", "1 dåse tomater", "salt" og "2-3 fed hvidløg" tolkes rigtigt |
| 5 | Opskrifter, backend: CRUD, favorit, URL-validering, ukendte linjer tilladt | developer | API'et virker i `http/requests.http`, og der er tests |
| 6a | Opskrifter, frontend: liste, søgning, favoritter og visning | developer | Opskrifter kan findes og læses på mobilen |
| 6b | Opskriftsformular: tekst → forhåndsvisning → koble eller oprette ukendte varer | developer | En opskrift kan skrives ind på under 2 minutter på mobilen |
| 7a | Ugeplan, backend med restereglerne | developer → qa-tester | Tests for gyldige og ugyldige rester består |
| 7b | Ugeplan, frontend: ugeskift, dage hjemme, personer, vælg ret, rester | developer | En uge med en restedag gemmes og vises korrekt |
| 8 | Listeberegning: skalering, rester, konvertering, summering, pakker, basisvarer, ukendte varer, "fra hvilke retter" | developer → qa-tester | Unit tests dækker alle regler ovenfor |
| 9 | Liste-persistens: sammenfletning, revision, PATCH, manuelle linjer | developer → qa-tester → code-reviewer | En afkrydsning overlever en planændring, og to samtidige PATCH på forskellige linjer gemmes begge |
| 10 | Liste, frontend: afdelinger, "har vi"/"købt", manuelle linjer, polling | developer → qa-tester | To browsere krydser af samtidig, og begge ser alt inden for få sekunder |
| 11a | Deploy: VPS (kun SSH-nøgler, firewall 22/80/443), prod-compose, Caddy, Clerk-produktion | developer → code-reviewer | Appen kører på HTTPS på en telefon |
| 11b | Backup: natlig `pg_dump -Fc`, kryptering, upload, 14 dages opbevaring, gendannelsestest | developer → code-reviewer | En backup er gendannet lokalt |
| 12 | PWA: manifest, ikoner, service worker, der kun cacher app-skallen | developer | Appen kan installeres på hjemmeskærmen |
| 13 | Afslutning: README og gennemgang for OWASP og privatliv i kode, seed og historik | code-reviewer → developer | Intet personligt i repoet, og README er opdateret |

Appen kan bruges i Netto efter trin 11. Trin 12 er lille og kan flyttes før trin 11.

## 4. Risici og åbne punkter

**Sikkerhed**

- Filtrér alle opslag på husstand, også underressourcer. Test, at fremmede id'er giver 404.
- `source_url` må kun være http(s). Frontenden bruger `textContent`, aldrig `innerHTML`.
- Sæt Clerk til invite-only (restricted), og opret de to brugere manuelt.
- Service workeren må aldrig cache API-svar.

**Privatliv**

- Dev-seed med opdigtede data ligger i `database/seed-dev.sql`. Den bruges kun lokalt.
- Clerk-id'er kommer kun fra `.env`.
- Backups er krypterede og ligger aldrig i repoet.

**Afrunding:** `persons/servings` kan give 2,000001 og dermed én pakke for meget. Derfor rundes der til 3 decimaler før `ceil`.

**Skal afgøres**

- Domæne. Clerks produktionsinstans kræver DNS-records på jeres eget domæne.
- Skal rester kunne gå fra søndag til mandag i ugen efter? I v1 kun inden for samme uge.
- Holder reglen "mindst 1 pakke", når enheden ikke kan konverteres?
- Skal de ekstra enheder ML, SPSK, TSK og PK med?
- Afkrydsning uden net i Netto kommer senere. v1 kræver net.

**Bevidst udskudt**

- v2: priser og budget, pris pr. portion, "sidst lavet" og forslag, kogetilstand, gram pr. stk, afkrydsning uden net.
- v3: forside med flere moduler, import fra URL, AI-forslag.
