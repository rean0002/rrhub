# Madplan v1: datamodel og byggeplan

Godkendt 5. november 2026. Bygges ét trin ad gangen.

## Beslutninger

| Spørgsmål | Beslutning |
|---|---|
| Hosting | Lille VPS (fx Hetzner), Docker Compose, Caddy til HTTPS, natlig krypteret `pg_dump`-backup væk fra serveren |
| Repo | Offentligt. Ingen rigtige navne, opskrifter eller persondata i kode, seed-data eller commits |
| Måltider | Kun aftensmad. `meal_type` er med i modellen, så frokost senere kun kræver en migration |
| Rester | En dag kan være "rester fra <dag>" i samme uge. Den giver ingen varer, og kildedagens ret skaleres op |
| Ukendte ingredienser | Må gemmes og kommer på listen som fri tekst under Kolonial |
| Afkrydsning | Det seneste tryk vinder ved samme vare. Uden net vises kun "Ingen forbindelse" |
| Indkøbslinjer | Viser, hvilke retter varen kommer fra |
| Enheder | ML, SPSK, TSK og PK kommer med ud over g/kg/dl/l/stk, fordi opskrifterne bruger dem hele tiden |
| Opskrifter (5. nov.) | Ingrediensgrupper, rodede mængder, ingredienser vist ved det trin, de bruges i, tips til sidst og ét valgfrit billede pr. ret. Krav fra `design/references/README.md` |
| Ugeplan-design (5. nov.) | Retning B, Tavlen (`design/ugeplan-retninger/b.html`): felter to og to med en farveflade pr. ret. Billedet fylder feltet, når der er et. Typografien kommer fra A (serif: Newsreader) og formuleringen "rester tirsdag" fra C. Personer vises kun, når en dag afviger fra husstandens standard |
| Opskrift, formular og liste (5. nov.) | Godkendt i `design/v1b/`. Rettens farveflade går igen overalt. Trin viser fede, skalerede mængder i selve teksten. Indkøbslisten har én rund knap pr. vare, og vælgeren "I butikken / Derhjemme" bestemmer, om den betyder Købt eller Har vi. Det skal prøves i praksis, og alternativet er en lille "Har vi"-knap pr. række. Forhåndsvisningen står under felterne i formularen. Ental og flertal ved skalering ("1 gulerødder") accepteres i v1 |
| Trinkoblinger (8. nov.) | Gemte trinkoblinger vinder ved genåbning, også hvis parseren eller kataloget siden ville koble anderledes. Manuelle koblinger gemmes ikke som sådan på serveren (evt. v2) |
| Varekoblinger (11. nov.) | En koblet ingrediens kan skiftes til en anden vare eller sættes til "Ikke en vare i kataloget". Gemte varekoblinger (også en fjernet) vinder ved genåbning som trinkoblingerne. Er linjen fundet via et alias, kan aliasset flyttes eller fjernes med det samme; ellers gælder rettelsen kun opskriften. Et eget flag for "bevidst ukendt" kræver en kolonne og venter (evt. v2) |
| Del-opskrifter (13. nov.) | En opskrift kan bruge en anden opskrift ("1 portion guacamole"), som kun findes én gang. Linjen er en ingrediens med `component_recipe_id` (ingen ny tabel), og "1 portion" betyder hele del-opskriften lavet én gang til rettens portioner: mængde × gange × personer / rettens servings. Kun ét niveau. En del-opskrift, der er i brug, kan ikke slettes (409 med retterne). Indkøbslisten viser kun rettens navn under "fra hvilke retter". Kogetilstanden sætter del-opskriftens trin ind efter det første trin, der nævner den. Valgt frem for ingrediensgrupper |
| Ingrediens ved flere trin (18. nov.) | En ingrediens kan stå ved flere trin ("skær løget", "kom løget i gryden"): tabellen `step_ingredient` i stedet for `recipe_ingredient.step_id`. Parseren kobler til hvert trin, der nævner ingrediensen (regel 11). Mængden vises kun ved det første trin; senere trin viser kun navnet. Indkøbslisten tæller ingrediensen én gang. API'et har `stepIndexes: [...]` i stedet for `stepIndex` |
| Tilpas til i dag (14. nov.) | En dag med en ret kan tilpasses uden at ændre opskriften: vælg fyld, fjern en ingrediens, ret en mængde eller tilføj en linje. Tilpasningen gemmes som ændringer i `recipe_adjustment` (CHOOSE, REMOVE, CHANGE, ADD) på dagen og peger på ingrediensen med gruppe og navn (TextKey), ikke med id, fordi en rettet opskrift får nye ingrediens-id'er. Findes ingrediensen ikke længere eller har den fået en anden enhed, ignoreres tilpasningen og vises som "findes ikke længere". En mængde gemmes som skrevet med det antal personer, den var til (`for_persons`), og skaleres til dagens personer inkl. rester. Restedage bruger kildedagens version. Skifter dagen ret, slettes tilpasningen. Del-opskriftens egne ingredienser kan ikke tilpasses i v1. Indkøbslisten, opskriften åbnet fra dagen (`opskrift.html?id=..&dato=..`) og kogetilstanden bruger dagens version. "Fra hvilke retter" ændres ikke. Bygges efter 11a, 11b og 12 og før 13 |
| Vælg fyld (14. nov.) | En gruppe kan markeres som "vælg selv" (`recipe_ingredient.choosable`), skrevet som `Fyld (vælg):` i teksten. Kun det valgte kommer på listen. Er intet valgt, kommer intet fra gruppen på listen, og Tavlen viser "Vælg fyld". En del-opskrifts vælg-selv-grupper tæller som alle valgt |
| Faste valg (14. nov.) | En dags tilpasning kan gemmes under et navn pr. ret (`recipe_variant`, fx "Vores sædvanlige"). Når det vælges, kopieres det ind i dagens kladde, og dagen peger ikke på det bagefter. Et fast valg som standard venter til v2. Skæres først, hvis tiden bliver knap |
| Kogetilstand (6. nov.) | En simpel udgave flyttes fra v2 til v1 (trin 6f): ▶ Start på en opskrift giver ét trin ad gangen i fuld skærm med trinnets egne, skalerede ingredienser, swipe eller Næste/Tilbage, skærmen holdes tændt (Wake Lock), og tips vises til sidst. Timere og oplæsning bliver i v2 |
| Timer i kogetilstanden (9. nov.) | Flyttes fra v2 til v1 som trin 10b, efter indkøbslisten: en tid i trinteksten ("5-6 minutter", "et kvarter", "1 time") bliver til en knap, der starter en nedtælling. Nedtællingen står i bjælken og fortsætter på tværs af trin. Når tiden er gået, vibrerer telefonen og der lyder en lyd. Uret regnes ud fra starttidspunktet, men alarmen kan komme for sent, hvis telefonen er låst eller appen er i baggrunden. Oplæsning bliver i v2 |
| Indsæt hele teksten (9. nov.) | Det meste kommer fra TikTok, og TikToks oEmbed giver ikke længere videoens tekst (afprøvet 9. nov.). At hente TikTok-siden strider mod vilkårene og bruges ikke. I stedet trin 6g: ét felt, hvor hele teksten indsættes, og parseren deler den selv i navn, portioner, ingredienser, trin og tips. Ingen AI i v1 (koster pr. brug og kræver en nøgle). Testtekster er opdigtede med samme opbygning som de rigtige |

## Grundvalg

- Pakker: `dk.rrhub.core` (login, husstand) og `dk.rrhub.madplan`.
- Lokale porte: db 5434 og app 8082, så den kan køre ved siden af billetsystem.
- Skemaet står samlet i `database/schema.sql`. Fra 13. nov. har dev-databasen rigtige opskrifter, så hver ændring af en eksisterende tabel kommer også som en idempotent migration i `database/migrations/` (tag en backup med `pg_dump` først). Brug aldrig `docker compose down -v`.
- Opsætningen genbruger billetsystem-fase1: ClerkConfig (iss/azp-tjek), stateless SecurityConfig og unit tests uden database.

## 1. Datamodel

```
household        id SERIAL PK, name VARCHAR(100) NOT NULL,
                 default_persons SMALLINT NOT NULL DEFAULT 2 CHECK (1..20)
                 -- schema.sql indsætter én række ('Husstand')

app_user         id SERIAL PK, household_id FK NOT NULL,
                 clerk_user_id VARCHAR(64) NOT NULL UNIQUE,
                 initials VARCHAR(3) NOT NULL,           -- vises som "Købt af B"; fra .env
                 created_at TIMESTAMPTZ

department       id SERIAL PK, household_id FK NOT NULL, name VARCHAR(50) NOT NULL,
                 sort_order SMALLINT NOT NULL, UNIQUE(household_id, name)
                 -- schema.sql indsætter de 10 afdelinger (Køl, Konserves og Krydderier kom til 18. nov.)

item             id SERIAL PK, household_id FK NOT NULL, name VARCHAR(100) NOT NULL,
                 department_id FK NOT NULL, unit VARCHAR(5) NOT NULL (pakkens enhed),
                 package_size NUMERIC(10,3) NULL CHECK (>0),
                 package_label VARCHAR(20) NULL,         -- "bakke", "dåse", "pose": "Ændret til 2 bakker"
                 is_staple BOOLEAN NOT NULL DEFAULT false,
                 UNIQUE INDEX (household_id, lower(name))
                 -- schema.sql seeder "Vand" som basisvare under Kolonial

item_alias       id SERIAL PK, household_id FK NOT NULL, alias VARCHAR(100) NOT NULL,
                 item_id FK ON DELETE CASCADE, UNIQUE INDEX (household_id, lower(alias))

recipe           id SERIAL PK, household_id FK NOT NULL, name VARCHAR(150) NOT NULL,
                 servings SMALLINT NOT NULL CHECK (1..50),
                 source_url VARCHAR(500) CHECK (source_url ~ '^https?://'),
                 notes TEXT NULL,                        -- tips til sidst
                 is_favorite BOOLEAN NOT NULL DEFAULT false,
                 image_updated_at TIMESTAMPTZ NULL,      -- NULL = intet billede; bruges også som ?v= til cache
                 created_at, updated_at

recipe_step      id SERIAL PK, recipe_id FK ON DELETE CASCADE,
                 position SMALLINT NOT NULL, text VARCHAR(2000) NOT NULL,
                 UNIQUE(recipe_id, position)

recipe_ingredient id SERIAL PK, recipe_id FK ON DELETE CASCADE, position SMALLINT NOT NULL,
                 group_name VARCHAR(60) NULL,            -- "Pulled and", "Desuden"
                 raw_text VARCHAR(200) NOT NULL,         -- kun sin egen del af en "+"-linje
                 name VARCHAR(100) NOT NULL (tolket navn),
                 item_id FK NULL (RESTRICT),             -- NULL = ukendt vare, kan kobles senere
                 amount_min NUMERIC(10,3) NULL,          -- interval: "3-4" giver amount_min 3, amount 4
                 amount NUMERIC(10,3) NULL CHECK (>0),
                 unit VARCHAR(5) NULL,
                 unit_label VARCHAR(20) NULL,            -- "fed", "skiver", "stængler", "knivspids"
                 note VARCHAR(100),
                 component_recipe_id FK recipe NULL ON DELETE RESTRICT,  -- del-opskrift (trin 6h): amount = gange,
                                                         -- unit NULL, unit_label 'portion'
                 CHECK (component_recipe_id IS NULL OR (item_id IS NULL AND unit IS NULL AND amount IS NOT NULL
                        AND amount_min IS NULL)), CHECK (component_recipe_id <> recipe_id),
                 UNIQUE INDEX (recipe_id, component_recipe_id) WHERE component_recipe_id IS NOT NULL,
                 CHECK (amount_min IS NULL OR (amount_min > 0 AND amount IS NOT NULL AND amount_min < amount)),
                 CHECK (unit IS NULL OR amount IS NOT NULL),
                 CHECK (unit IS NULL OR unit_label IS NULL OR unit = 'PK'),
                 choosable BOOLEAN NOT NULL DEFAULT false,  -- "vælg selv"-gruppe (trin 7d), ens i hele gruppen
                 CHECK (NOT choosable OR group_name IS NOT NULL)
                 -- "1 bundt koriander": unit PK + unit_label 'bundt', så ordet kan vises

step_ingredient  step_id FK recipe_step ON DELETE CASCADE, ingredient_id FK recipe_ingredient ON DELETE CASCADE,
                 PRIMARY KEY (step_id, ingredient_id), INDEX (ingredient_id)
                 -- hvilke trin en ingrediens bruges i; trin og ingrediens hører til samme opskrift

recipe_image     recipe_id INTEGER PK FK recipe ON DELETE CASCADE,
                 data BYTEA NOT NULL CHECK (octet_length(data) <= 1048576),
                 width SMALLINT NOT NULL, height SMALLINT NOT NULL,
                 uploaded_at TIMESTAMPTZ NOT NULL, uploaded_by FK app_user NULL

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

recipe_adjustment id SERIAL PK, plan_meal_id FK ON DELETE CASCADE,  -- dagens tilpasning (trin 7e)
                 recipe_id FK ON DELETE CASCADE,         -- retten, den er lavet til
                 position SMALLINT NOT NULL, UNIQUE(plan_meal_id, position),
                 kind VARCHAR(10) CHECK IN ('CHOOSE','REMOVE','CHANGE','ADD'),
                 group_name VARCHAR(60) NULL, name VARCHAR(100) NOT NULL,  -- til visning ("findes ikke længere")
                 group_key TEXT NULL, name_key TEXT NULL, -- TextKey i Java, '' uden gruppe; kun CHOOSE/REMOVE/CHANGE
                 occurrence SMALLINT NOT NULL DEFAULT 0, -- n'te linje med samme gruppe og navn (0 = første)
                 raw_text VARCHAR(200) NULL,             -- ADD: "1 dåse majs"
                 item_id FK NULL ON DELETE SET NULL,     -- ADD: varen, NULL = ukendt
                 amount_min, amount NUMERIC(10,3), unit, unit_label, -- CHANGE: linjens enhed; ADD: tolket
                 note VARCHAR(100) NULL,                 -- ADD
                 for_persons SMALLINT NULL CHECK (1..140), -- CHANGE og ADD: personerne, mængden er til
                 CHECK: kun ADD har raw_text, item_id og note og ingen nøgler; CHANGE har amount og for_persons;
                 ADD har for_persons; CHOOSE/REMOVE har ingen mængde,
                 UNIQUE INDEX (plan_meal_id, kind, group_key, name_key, occurrence) WHERE kind <> 'ADD'

shopping_list    id SERIAL PK, week_plan_id FK UNIQUE ON DELETE CASCADE,
                 revision BIGINT NOT NULL DEFAULT 0, generated_at TIMESTAMPTZ

shopping_list_line id SERIAL PK, shopping_list_id FK ON DELETE CASCADE,
                 source VARCHAR(10) CHECK IN ('GENERATED','MANUAL'),
                 item_id FK NULL, text VARCHAR(150) NULL,
                 text_key TEXT NULL,              -- nøglen for ukendte navne, regnet ud i Java (TextKey), kun på
                                                  -- genererede linjer uden vare
                 department_id FK NULL,
                 needed_amount NUMERIC(10,3) NULL, needed_unit VARCHAR(5) NULL, packages INTEGER NULL,
                 amount_text VARCHAR(100) NULL,   -- fx "500 g + 2 stk" eller "3 fed"
                 recipe_names VARCHAR(300) NULL,  -- fx "Lasagne, Linsedal" (hvilke retter varen kommer fra)
                 status VARCHAR(10) NOT NULL DEFAULT 'OPEN' CHECK IN ('OPEN','HAVE','BOUGHT'),
                 needs_recheck BOOLEAN NOT NULL DEFAULT false,
                 updated_at TIMESTAMPTZ, updated_by FK app_user NULL,
                 CHECK (item_id IS NOT NULL OR text IS NOT NULL),
                 UNIQUE INDEX (shopping_list_id, item_id) WHERE source='GENERATED' AND item_id IS NOT NULL,
                 UNIQUE INDEX (shopping_list_id, text_key) WHERE source='GENERATED' AND item_id IS NULL
                 -- genererede linjer uden vare = ukendte ingredienser, lagt under Kolonial. text_key i stedet
                 -- for lower(text), fordi Java og PostgreSQL ikke altid er enige om små bogstaver (fx "ΟΔΟΣ")
```

**Enheder** (CHECK i databasen og Java-enum med dimension og faktor):

- Masse: `G`=1, `KG`=1000
- Volumen (ml som base): `ML`=1, `DL`=100, `L`=1000, `SPSK`=15, `TSK`=5
- Antal: `STK`
- Pakke: `PK` (dåse, pose, bundt) tæller direkte som hele pakker
- Ord som fed, skiver og stængler er ikke enheder. De gemmes i `unit_label` og kan ikke omregnes.
- Pakkeord som bundt, dåse og pose giver `PK`, og ordet gemmes også i `unit_label`, så visningen kan skrive "1 bundt".

### Begrundelser

- **Husstand:** `household_id` står på rodtabellerne, og alle opslag hedder `findByIdAndHouseholdId`. Det forhindrer, at man henter andres data ved at ændre et id i URL'en (OWASP A01). Medlemmer og deres initialer kommer fra `.env` (`HOUSEHOLD_MEMBERS=user_xxx:A,user_yyy:B`) og indsættes ved opstart. Der er ingen rigtige id'er eller navne i repoet.
- **Fede mængder i trinteksten:** hvor i teksten en ingrediens nævnes, gemmes ikke. Serveren regner det ud ved `GET` med samme matcher som regel 11, kun for de ingredienser, der er koblet til trinnet, og sender `steps[].mentions: [{ingredientId, start, end}]`. Koblede ingredienser, som teksten ikke nævner, vises i en kort liste under trinnet.
- **Standardantal personer:** `household.default_persons` bruges, når en dag sættes til hjemme. Tavlen viser kun personer, når en dag afviger.
- **Måltid:** `meal_type` har kun 'DINNER' nu. Personer ligger pr. måltid. "Hjemme" betyder, at der findes en `plan_meal` for dagen.
- **Ugedag:** `day_of_week` (1-7) i stedet for en dato, så en dag ikke kan ligge uden for ugen.
- **Rester:** `leftovers_from_id` peger på en tidligere dag i samme uge, som selv har en ret og ikke er rester. Kildedagen skaleres med `(egne personer + personer på restedage) / servings`. Slettes kildedagen, bliver restedagen tom.
- **Mængder:** `NUMERIC` og `BigDecimal`, aldrig double. Mængden gemmes som skrevet og konverteres først ved summering.
- **Intervaller:** opskriften viser "3-4 andelår", og når der skaleres, skaleres begge tal. Indkøbslisten bruger den høje værdi (`amount`).
- **Grupper:** en kolonne på ingrediensen og ingen ny tabel. Gruppenavnet bruges kun til visning.
- **Ingredienser pr. trin:** en ingrediens kan høre til flere trin (`step_ingredient`, 18. nov.; før højst ét med `recipe_ingredient.step_id`, migration `2026-11-18-ingrediens-flere-trin.sql`). Mængden vises kun ved det første trin, så den ikke ser dobbelt ud, og indkøbslisten tæller linjen én gang. Slettes et trin eller en ingrediens, forsvinder koblingen (CASCADE).
- **Billedet i Postgres** (bytea, egen tabel): det kommer automatisk med i backup, slettes sammen med retten og bruger samme husstandstjek. JPA bruger `byte[]` **uden** `@Lob`, ellers fejler `ddl-auto=validate`.
- **Farveflade pr. ret** regnes ud fra opskriftens id (fx `id % 6`), så der gemmes ingenting.
- **Pris:** venter til v2 (én migration: `package_price_ore INTEGER`).
- **item_alias:** har man én gang koblet "fløde" til "Piskefløde 38%", matcher det automatisk næste gang. Et ord må kun pege på én vare: et alias må ikke være en anden vares navn, og en vare må ikke hedde det samme som en anden vares alias (409 i begge retninger, besluttet 5. nov.). Derfor finder parseren altid højst ét match.
- **Slettede opskrifter:** `recipe_id ON DELETE SET NULL` i gamle ugeplaner. Til v2 bliver det måske en `archived`-kolonne.
- **Tilpas til i dag (trin 7e):** `recipe_adjustment` hører til dagen (husstanden følger `plan_meal` -> `week_plan`) og slettes med dagen og med retten (`CASCADE`). Skifter dagen ret, sletter `WeekPlanService` den. Dagens version regnes ud af `DayIngredientsCalculator` (ren beregning, unit-testet):
  1. Start fra opskriftens linjer. En ændring gælder linjen med samme gruppe og navn (`TextKey`) og samme nummer blandt linjerne med den gruppe og det navn (`occurrence`, så "hvidløg" to gange i dejen er to linjer); findes det nummer ikke længere, passer ændringen ikke. Ændringer til en anden ret ignoreres.
  2. CHOOSE: i en "vælg selv"-gruppe tæller kun det valgte. Intet valgt giver intet fra gruppen og `needsChoice`. En del-opskrifts "vælg selv"-grupper tæller som alle valgt.
  3. REMOVE: linjen tæller ikke.
  4. CHANGE: ny mængde til `for_persons`, men kun hvis linjen stadig har en mængde og samme `unit` og `unit_label`.
  5. ADD: til sidst i gemt rækkefølge.
  En ændring, der ikke passer længere (linjen findes ikke, anden enhed, ikke længere "vælg selv"), ignoreres og vises som "findes ikke længere" (`stale`). Mængden pr. linje er `amount × dagens personer inkl. rester / for_persons` (for opskriftens linjer `/ servings`). Restedage bruger kildedagens version. `adjusted` er sand, når dagen har en gemt ændring (også en stale).

### Regler for indkøbslisten

0. **Dagens version (trin 7e):** hver ret tæller med dagens tilpasning (se "Tilpas til i dag" under Begrundelser): kun det valgte fyld, ingen fjernede linjer, rettede mængder og tilføjede linjer. "Fra hvilke retter" viser stadig kun rettens navn.
1. **Planen ændres efter afkrydsning:** listen genberegnes på serveren ved hver planændring og slås sammen med den gamle liste pr. vare.
   - Varen findes stadig: mængde og pakker opdateres, og status bevares. Stiger antal pakker på en afkrydset linje, går den tilbage til OPEN og markeres "ændret".
   - Varen er ikke længere nødvendig: linjen slettes.
   - Manuelle linjer røres aldrig.
   - Ændringer i opskrifter eller katalog slår igennem ved næste planændring eller med "Opdater liste".
2. **Ukendte ingredienser:** en opskrift kan godt gemmes med ukendte linjer (`item_id` NULL), så indtastning går hurtigt.
   - På indkøbslisten bliver de fri tekst under Kolonial.
   - Ens navne lægges sammen, hvis enhederne kan omregnes til hinanden (2 dl + 1 l = 1200 ml). Ellers vises de som tekst ("2 dl + 1 stk").
   - Opskriften viser "1 skal tjekkes", indtil linjen er koblet.
3. **Antal pakker:**
   - Mængden pr. linje er `amount × personer / servings`. Ved intervaller bruges den høje værdi.
   - Summen pr. vare regnes i basisenhed og rundes til 3 decimaler. Derefter er `packages = ceil(sum / package_size)`.
   - `PK`-mængder lægges direkte til pakker. Mængden og PK-delen rundes op hver for sig, så der hellere købes én pakke for meget end for lidt.
   - Dele, der ikke kan omregnes (også `unit_label` som "3 fed"), vises som tekst og giver mindst 1 pakke.
   - Uden pakkestørrelse vises kun den summerede mængde.
   - Basisvarer kommer aldrig automatisk på listen. Det gælder også vand.

### Parser

Parseren tager tre tekstfelter (ingredienser, fremgangsmåde og titel) og giver en forhåndsvisning, før opskriften gemmes.

**Ingredienser, linje for linje:**

1. En linje uden tal i starten, der ender på ":", er en gruppeoverskrift. Den gælder for linjerne under den.
   - **"Vælg selv" (trin 7d):** ender navnet på "(vælg)" ("Fyld (vælg):", også "Fyld(vælg):" og "(VÆLG)"), er gruppen "vælg selv" (`choosable`), og navnet gemmes uden "(vælg)" ("Fyld"). "(vælg)" midt i navnet tæller ikke. Står samme gruppe flere steder, er den "vælg selv" på alle sine linjer, hvis bare én af overskrifterne har mærket. En overskrift, der kun er "(vælg):", ignoreres som en tom overskrift.
2. **Live Text:** linjer, der er brudt midt i en ingrediens, sættes sammen. Det sker, når den forrige linje ender på "+", eller når linjen selv starter med "+". Det sker også, når den forrige linje (eller dens sidste "+"-del) kun er en mængde med eller uden enhed ("1", "1 dl", "3 fed"), og linjen ikke starter med et tal og ikke er en overskrift.
   - Punkttegn, emoji og symboler i starten af en linje fjernes ("•", "✅", "👉"), også "-" uden mellemrum efter ("-½ lb", "-neutral oil"). Det samme gør nummerering foran en mængde ("1. 2 æg", "2) 1 dl mælk").
3. En linje deles ved "+", og hver del tolkes for sig i samme gruppe.
   - **"og"/"and"/"&":** en linje uden tal som "Salt og friskkværnet peber" eller "Salt and pepper to taste" er to ingredienser, når hver side er 1-3 ord uden bindestreg, skråstreg, komma eller parentes, og der kun er ét "og". "efter smag"/"to taste" kommer med på begge. Linjen deles ikke, når den starter med "lidt", "en", "et", "a", "ca." eller "evt.", eller når hele navnet er en vare i kataloget ("Mac and cheese"). "salt og peber-mix" og "Salt, peber og olie" deles heller ikke. Forhåndsvisningen viser "Delt fra …" som ved "+".
4. **Mængde:** "2", "1,5", "1.5", "1/2", "½" og "1 ½". Intervallet "3-4" (eller "3–4", "3 til 4" og "4 eller 5") giver `amount_min` 3 og `amount` 4.
   - Punktum efterfulgt af præcis 3 cifre er tusindtal ("1.000 g" er 1000 g). Komma er altid decimaltegn.
   - "ca.", "cirka" og "evt." foran mængden bliver note ("ca.", "evt.").
   - "2 x 400 g" giver 800 g med noten "2 x 400 g". Det sker kun, når der står et tal med enhed efter x.
5. **Enhed:** synonymer oversættes (gram, liter, ltr, dåse, ds, pk, pose …). "pk" og "ds" giver `PK` med label "pk" og "dåse". Fed, skive(r), stængel/stængler, kvist/kviste, rulle/ruller, plade/plader, knivspids og håndfuld bliver `unit_label` ("1 rulle butterdej"). Engelsk "clove(s)" bliver `unit_label` "fed", men kun med et ord efter: "4 cloves garlic" er 4 fed, og "4 cloves" alene er krydderiet (navnet "cloves"). Mængde uden enhed giver `STK`. Ingen mængde ("salt", "Kogte ris") giver mængde og enhed NULL.
6. **Amerikanske enheder** omregnes, og `raw_text` beholder det skrevne. tbsp og tbsps bliver SPSK, tsp og tsps bliver TSK, 1 cup bliver 237 ml, 1 oz bliver 28 g, 1 lb bliver 454 g, og 1 fl oz bliver 30 ml. Forhåndsvisningen viser "omregnet fra 1 cup".
7. **Navn og note:**
   - Tekst i parentes og tekst efter komma bliver note.
   - Ved " eller " bliver første alternativ navnet, og resten bliver note ("eller sirup").
   - Navnet er det længste ord-prefix, der matcher en vare eller et alias, og resten bliver note.
   - Uden match markeres linjen som ukendt med to valg: "Vælg vare" (gemmer alias) eller "Opret vare".
   - **Tillægsord:** står der "stor(t)", "lille", "små", "god", "tør", "frisk", "fin", "hel" (eller engelsk "large", "fresh", "good" …) foran navnet, ser katalogopslaget bort fra det, så "1 stort løg" kobles til Løg og "god kyllingefond" til Kyllingefond. Navnet beholder tillægsordet ("stort løg").
   - **Formål bliver note:** "til pensling", "til servering", "til pynt", "til stegning", "efter smag", "for brushing", "for serving", "to taste" og lignende efter navnet ("1 æggeblomme til pensling"). Kun kendte formålsord, så "pasta til lasagne" bliver ved navnet.
   - **Mængden inde i linjen:** "Saften fra ½ citron", "Skal og saft af 1 citron", "Juice of 1 lemon" og "Zest and juice of 1 lemon" giver mængden og navnet efter "fra"/"af"/"of", og ordene foran bliver note ("saft", "skal og saft", "juice"). Højst 4 ord foran.
   - **Mængden til sidst:** "Kartofler, 1 kg", "Løg, 2" og "Kartofler 1 kg" læses som "1 kg Kartofler". Uden komma skal der stå en enhed, så "Hvedemel type 00" ikke ændres. `raw_text` beholder linjen, som den er skrevet.
   - "lidt" og "en smule" uden mængde bliver note ("lidt salt" giver salt med noten "lidt"). En "+"-del, der kun er "lidt …" uden en kendt vare ("100 g smør + lidt ekstra"), bliver note på delen før.

**Fremgangsmåde:**

8. **Ét trin pr. linje:** nummerering som "1.", "1)", "1/", "1 -", "1️⃣", "Trin 1:" og "Step 1:" fjernes, og det samme gør punkttegn og emoji i starten (som i regel 2). "1.5 dl", "1/2 dl" og "2-3 minutter" røres ikke.
   - En linje sættes sammen med den forrige, hvis den forrige ikke ender på . ! ? eller :, og linjen starter med lille bogstav eller et tal ("simre i" / "20 minutter") (Live Text). En forkortelse sidst på linjen ("ca.", "evt.", "min.", "fx.", "bl.a.", "inkl.", "kl." …) er ikke et sætningsslut. En nummereret linje starter altid et nyt trin.
   - Teksten deles ikke ved punktum.
   - Tomme linjer giver ikke trin, men de er et afsnitsskift: linjerne før og efter sættes ikke sammen. En linje, der kun er "Trin 2", giver intet trin.
9. **Tips:** et afsnit, der starter med "Tip:", "Tips:", "Note:", "Notes:", "Noter:" eller "NB:" (også med emoji foran, "💡 Tip:") (uanset store og små bogstaver), flyttes til `notes`. Ordet og kolonet fjernes. Afsnittet slutter ved næste tomme linje eller næste nummererede linje, så trin efter et tip ikke forsvinder. Flere tips står i `notes` på hver sin linje. Linjer, der kun er hashtags, fjernes, og det samme gør hashtags sidst på en linje.
10. **°F:** temperaturer i °F omregnes til °C og rundes til nærmeste 5 ("350°F" bliver "175 °C"). Andre tal i teksten røres ikke.
    - Med gradtegn, "grader F" og "fahrenheit" omregnes alle tal fra 0 til 999, også intervaller ("350-375°F" bliver "175-190 °C"). Et F alene ("350 F") omregnes kun mellem 150 og 550 og ikke før en bindestreg ("2 F-16").
    - Står Celsius allerede ved siden af ("350°F (180°C)"), fjernes °F-delen, og Celsius beholdes som skrevet.
11. **Automatisk kobling til trin:** trinene gennemgås i rækkefølge, og hver ingrediens kobles til hvert trin, der nævner den ("Hak løget" og "Kom løget i gryden"). Før 18. nov. kun til det første.
    - **Gruppen** får trinnet, når trinnet nævner den tydeligt: gruppens navn (eller dens længste ord på mindst 5 bogstaver) står bøjet ("saucen", "dressingen", "agurkesalaten"), eller der står "til", "alle", "øvrige" eller "resten af" lige foran ("øvrige ingredienser til pulled and"). Så kobles hele gruppen, men kun hvis ingen af dens ingredienser er koblet til et tidligere trin. En gruppe kobles altså højst én gang som gruppe. "Varm olien op i en wok" kobler ikke gruppen "Wok", og "server gryderetten" til sidst trækker ikke hele gryderetten med. En ingrediens, som et senere trin selv nævner ("server gryderetten med ris"), kobles dog også dér, selv om den kom med via gruppen. Det længste ord bruges ikke, hvis det også er en af gruppens ingredienser ("gochujang" i "Gochujang-mayo").
    - **Ellers** kobles ingrediensen, hvis et ord i trinnet nævner dens navn, varens navn, varens aliasser i kataloget ("fløden" for Piskefløde, "mel" for Hvedemel) eller navnets sidste ord. Ordet skal starte med navnet, så "løg" ikke matcher "hvidløg". Resten af ordet skal være en bøjningsendelse ("agurken", "andelårene", "smørret", "æggene") eller, for navne på mindst 4 bogstaver, resten af et sammensat ord, der ikke starter med et andet kendt varenavn: "citron" matcher "citronskal", men "peber" matcher ikke "peberfrugten", og "sukker" ikke "sukkerærterne". Navne på "-er" med mindst 7 bogstaver matcher også stammen med en bøjningsendelse ("tomater" matcher "tomaten", men ikke "tomatpuréen").
    - **Madverber:** smør, rasp, salt, mel og olie står ubøjet først i en sætning som verber ("Smør en springform", "Rasp skallen af citronen"). Kommer der hverken komma, "og", "eller" eller "samt" efter, kobler ordet kun en ingrediens uden mængde (fx "Smør" under "Til formen"). "Smørret" og "Smør og sukker piskes" er ingrediensen. Peber og "pisk" er ikke med: "Peber" er ikke bydeform, og pisk er ikke en vare.
    - Ordreglen gælder også en ingrediens, der allerede er koblet til et tidligere trin: den får trinnet med.
    - Står samme vare (samme `itemId`, eller samme navn for ukendte varer) i flere grupper, kobles kun én af dem til trinnet: den i gruppen med flest andre træf i trinnet (så "Vend kødet i soya og hvidløg" tager marinadens soya, ikke saucens). Ved lighed en, der endnu ikke er koblet til noget trin (så "sukker" i dejen og i glasuren fordeles på hver sit trin), og ellers den første. Har trinnet allerede fået varen via en gruppe, kobles ingen flere.
    - Ingredienser uden navn kan kun kobles via gruppen. Basisvarer kobles som alle andre.
    - De fede ord i trinteksten (`steps[].mentions`) findes med samme ordregel (`IngredientMentions`), men madverber bliver ikke fede. Der er aldrig overlap. Det længste træf vinder, og ved samme længde slår hele navnet stammen.
    - I forhåndsvisningen kan man fjerne eller tilføje en ingrediens på et trin med et tryk. En ingrediens fra et andet trin tilføjes (og bliver også stående dér). Det, der gemmes, er det, man ser.

**Hele teksten (trin 6g):** `POST /api/recipes/split` deler en hel indsat tekst (mest fra TikTok) i navn, portioner, ingredienser, fremgangsmåde og tips. Svaret er tekst til formularens felter, som derefter tolkes efter regel 1-11 som altid, så alt kan rettes. Der bruges ingen AI.

12. **Rensning:** linjer, der kun er hashtags og @-navne ("#mad #nemt @Brand"), fjernes, og det samme gør hashtags og @-navne sidst på en linje. "-", "–", "•" og "*" foran en linje fjernes, også uden mellemrum efter.
13. **Ingredienserne starter** efter en kendt overskrift: "Du skal bruge", "Det skal du bruge", "Ingredienser", "Ingredients", "You will need" og lignende, med eller uden kolon og emoji, og også med portioner i ("Ingredienser (4 personer):"). Uden overskrift starter de ved den første linje, der begynder med en mængde eller et "-"-punkt, og hvor linjen lige under også ligner en ingrediens (en mængde, et punkt, en gruppe eller et par ord uden punktum, som "Salt" og "Chiliflager"). En gruppeoverskrift med kolon lige over den første ingrediens ("Beef Marinade:") hører med.
14. **Før ingredienserne** er alt intro, som springes over og vises sammenfoldet i formularen, så man kan se, at intet vigtigt er tabt. Undtagelser:
    - **Portioner** findes i alle linjer før ingredienserne (den nærmeste vinder) og i overskriften: "– 4 personer", "| 4 personer", "til 4 pers.", "(4 portioner)", "Serves 4", "4 servings" og "Servings: 4". Kun 1-50 tæller.
    - En linje, der kun er portioner og tid ("3 personer | 40 minutter", "Serves 2 | Prep time: 10 mins"), bruges til portioner og fjernes helt. Etiketter foran tiden ("Prep time:", "Cook time:", "Tid:", "Arbejdstid:", "Tilberedningstid:") fjernes med tiden. Tiden gemmes ikke.
    - En linje, der starter med en tid ("30 min aftensmad til hele familien"), er intro og aldrig en ingrediens.
    - **Navnet** kan kun være den sidste linje før ingredienserne (eller deres overskrift), der ikke kun er portioner eller tid. Den er navnet, hvis den
        - står med STORE BOGSTAVER ("RETNAVN – 4 personer", "DISH NAME:"), og så skrives den om til almindelig skrift ("Linsegryde med kokos"),
        - har portioner adskilt af – - | : eller en parentes ("Linsedal | 4 personer", "Gryde (4 personer)"), men ikke en sætning som "Opskriften er til 4 personer.", eller
        - står lige over en kendt ingrediensoverskrift og er 2-6 ord uden sætningstegn til sidst og uden emoji ("Cremet linsegryde med kokos" over "Ingredienser:").
      Portioner, tid, kolon, streger og emoji i enderne fjernes. En opfordring er aldrig et navn: ord som "gem", "save", "følg", "follow", "link", "opskrift" eller "recipe", ! eller ? til sidst, eller over 8 ord ("GEM DEN TIL SENERE 🔥"). Navnet afkortes til højst 150 tegn ved et ordskifte. Ellers er navnet tomt, og formularen beder om det.
15. **Ingredienserne slutter** ved en overskrift for fremgangsmåden ("Sådan gør du", "Fremgangsmåde", "Instructions", "Method" …), ved "Tips:", ved et nummereret trin ("1. Tænd ovnen") eller ved en linje, der er en hel sætning (punktum til sidst og mindst 6 ord, over 12 ord, eller to sætninger). Uden overskrift fortsætter blokken over en tom linje, hvis det næste er en ingrediens med mængde eller punkt eller en ny gruppe, og ellers slutter den.
    - Efter en tom linje fortsætter ingredienserne kun, hvis næste linje starter med en mængde eller et "-"-punkt (og ikke er en sætning på mindst 4 ord som "200 g smør smeltes i en gryde."), eller er en gruppe- eller ingrediensoverskrift. Ellers starter trinene der ("Pisk æg og mælk sammen."). Det gælder med og uden overskrift.
    - En linje uden mængde, der ender på . ! ?, er et trin, også når den er brudt over flere linjer med Live Text ("Pisk æggene med" / "lidt salt.").
    - En nummereret linje er et trin, også når der står en mængde efter nummeret, hvis resten er en sætning ("1. 2 æg piskes med mælk."). "1. 2 æg" er stadig en ingrediens.
    - En gruppe med STORE BOGSTAVER lige over den første ingrediens ("MARINADE:") er en gruppe, når blokken har flere grupper. Er den den eneste, er den navnet.
    - Grupper med kolon beholdes. En generisk gruppe ("Other Ingredients:", "Andet:", "Øvrige:", "Diverse:") giver ingen gruppe: dens linjer flyttes øverst, fordi en linje under en gruppe ellers hører til den (regel 1).
16. **Trin:** resten efter ingredienserne, uden overskriften. Har teksten mindst to nummererede trin, er teksten efter det sidste nummererede trin tips. Linjer lige under det sidste trin (uden tom linje imellem) hører dog med, hvis de fortsætter sætningen (Live Text som i regel 8), eller hvis de er en kort sætning på højst 5 ord med punktum ("Server straks."). Er trinene afsnit uden numre, er alt trin, også en sidste "Server i skåle …".
17. **Tips:** én linje pr. afsnit i tips-feltet. "Tip:", "Tips:" og "Notes:" foran fjernes, også med emoji foran ("💡 Tip:"), og en overskrift som "Tips:" alene på en linje starter altid tips. En afslutning, der kun er ord som "Velbekomme!", "Enjoy!", "God fornøjelse" eller "Rigtig god fornøjelse – og velbekomme! 💛", fjernes og bliver hverken trin eller tip (også som sidste afsnit, når trinene er afsnit). Emoji-punkter i starten af en linje ("✔️", "▪️", "🔸") fjernes fra ingredienser og trin. Hele teksten må højst være 20.000 tegn, og findes der ingen ingredienser, bliver alt efter en evt. overskrift for fremgangsmåden til trin.

**Titel:** "… | 4 personer" i titlen udfylder portioner og fjernes fra navnet. Det sker kun i frontend.

**Testeksempler**

| Input | Forventet |
|---|---|
| `Pulled and:` | gruppe "Pulled and", ingen ingrediens |
| `Fyld (vælg):` / `500 g skinke` | gruppe "Fyld", choosable, 500 G "skinke" |
| `3-4 andelår` | amountMin 3, amount 4, STK, "andelår" |
| `1 dl soya` | 1, DL, "soya" |
| `4 spsk brun farin` | 4, SPSK, "brun farin" |
| `3 fed hvidløg + 3 skiver ingefær + 1` / `kanelstang + 2 stjerneanis` / `+ Vand til at dække kødet` (3 linjer) | 5 ingredienser: 3 fed hvidløg, 3 skiver ingefær, 1 STK kanelstang, 2 STK stjerneanis og vand (basisvare, note "til at dække kødet") |
| `1,5 agurk` | 1,5 STK "agurk". Ved halvt så mange personer vises "0,75 agurk" |
| `2 stængler forårsløg` | 2, label "stængler", "forårsløg" |
| `1 spsk sukker eller sirup` | 1, SPSK, "sukker", note "eller sirup" |
| `2 spsk sesamfrø (ristede)` | 2, SPSK, "sesamfrø", note "ristede" |
| `150 g mayo` | 150, G, "mayo" |
| `Kogte ris` | ingen mængde, "kogte ris" |
| `1.000 g mel` | 1000, G, "mel" |
| `ca. 500 g kartofler` | 500, G, "kartofler", note "ca." |
| `2 x 400 g kikærter` | 800, G, "kikærter", note "2 x 400 g" |
| `100 g smør + lidt ekstra` | én ingrediens: 100, G, "smør", note "lidt ekstra" |
| `1 cup` / `8 oz` / `1 tbsp` | 237 ml / 227 g / 1 SPSK, markeret som omregnet |
| Trin `Bland mayo med gochujang og soya.` | kobles til mayo, gochujang og soya fra gruppen "Gochujang-mayo" |
| Trin `Kom andelår samt øvrige ingredienser til pulled and i en gryde …` | hele gruppen "Pulled and" |
| `… ved 350°F i 1,5 time` | "… ved 175 °C i 1,5 time" |
| `Tip: …` | flyttes til notes |
| `Salt og friskkværnet peber` | to ingredienser: "Salt" og "friskkværnet peber" |
| `Salt and pepper to taste` | "Salt" og "pepper", begge med noten "to taste" |
| `Saften fra ½ citron` | 0,5 STK "citron", note "saft" |
| `1 æggeblomme til pensling` | 1 STK "æggeblomme", note "til pensling" |
| `Kartofler, 1 kg` | 1 KG "Kartofler" |
| `1 rulle butterdej` | 1, label "rulle", "butterdej" |
| `4 cloves garlic` / `4 cloves` | 4, label "fed", "garlic" / 4 STK "cloves" |
| `1 stort løg` | navnet "stort løg", kobles til Løg |

Testene bruger kun enkelte generiske linjer og en opdigtet ret med samme struktur (tre grupper og et navn, der går igen), aldrig en rigtig opskrift.

### Samtidige ændringer

- Hver afkrydsning er sin egen PATCH på én linje, der sætter én status. To personer, der krydser forskellige varer af, kan derfor aldrig overskrive hinanden.
- Trykker begge på **samme** vare, vinder det seneste tryk. Der er ingen version-kolonne og ingen 409. Den anden ser resultatet ved næste polling.
- `updated_by` gemmes, så UI'et kan vise "Købt af B".
- `shopping_list.revision` tælles op i samme transaktion ved hver ændring (`UPDATE ... SET revision = revision + 1`, som også låser rækken).
- Uden net vises "Ingen forbindelse", og knapperne er slået fra.
- Klienten poller hvert 4. sekund med `?sinceRevision=n`. Er listen uændret, svarer serveren 204. Ellers sendes hele listen.
- Polling holder pause, når fanen er skjult.

### Billedet

- **Browseren:** `<input type="file" accept="image/*">` giver både kamera og fotobibliotek. Billedet tegnes på et canvas, så den længste side højst er 1200 px, og gemmes som JPEG med kvalitet 0,8 (typisk 150-300 KB). Canvas tager hverken EXIF eller GPS med, og HEIC fra iPhone bliver til JPEG.
- **Serveren stoler ikke på browseren:**
  - Spring har grænserne `max-file-size=1MB` og `max-request-size=2MB`.
  - Filen skal starte med JPEG-signaturen.
  - Størrelsen læses med `ImageReader` før afkodning, og en længste side over 1600 px afvises. Det beskytter mod dekompressionsbomber.
  - Billedet afkodes og gemmes igen som JPEG med ImageIO, så al metadata forsvinder.
  - Svaret er altid `image/jpeg`, og filnavnet bruges aldrig.
- **Kun for indloggede:** billedet hentes med `fetch` og Authorization-header og vises via `URL.createObjectURL`. Service workeren cacher det aldrig.
- **Eget billede erstatter kildens:** der er kun ét billede pr. ret, og en ny upload erstatter det gamle efter en bekræftelse.

## 2. REST-endpoints

Alle kræver Clerk-token og husstandsmedlemskab, undtagen `/api/clerk-config`.

- `GET /api/clerk-config`, `GET /api/me`
- `GET /api/departments`, `PUT /api/departments/order` `{ids:[...]}`
- `GET /api/items?q=`, `POST /api/items`, `PUT /api/items/{id}`, `DELETE /api/items/{id}` (409 hvis den bruges)
- `POST /api/items/{id}/aliases` `{alias}`
- `POST /api/recipes/parse` `{name, ingredientsText, stepsText}` → `{name, servings|null, ingredients:[{rawText, splitFrom|null, group, amountMin, amount, unit, unitLabel, name, note, itemId, itemName, isStaple, convertedFrom|null, stepIndexes:[...], matchedAliasId|null, matchedAlias|null, choosable}], steps:[{text}], notes, unknownCount}`. `itemName` er katalognavnet ("= Sojasauce"), og `splitFrom` er den oprindelige "+"-linje. `matchedAliasId`/`matchedAlias` er aliasset, varen blev fundet via (null ved varens eget navn), så formularen kan flytte eller fjerne det, når en kobling rettes
- `POST /api/recipes/split` `{text}` (højst 20.000 tegn) → `{name|null, servings|null, ingredientsText, stepsText, notes|null, skippedLines:[...]}` (regel 12-17). Rører ikke databasen. Frontenden udfylder felterne og kalder derefter `parse`
- `GET /api/recipes?q=&favorite=` (med `imageVersion`), `GET /api/recipes/{id}` (med `ingredients[].choosable` (trin 7d), `ingredients[].stepIndexes`, `steps[].ingredientIds`, `steps[].mentions`, `notes`, `imageVersion` og fra trin 6h `ingredients[].componentRecipeId/componentRecipeName` og `components: [{recipeId, name, servings, ingredients, steps, notes}]`)
- `POST /api/recipes`, `PUT /api/recipes/{id}` `{name, servings, sourceUrl, notes, steps:[{text}], ingredients:[{rawText, group, amountMin, amount, unit, unitLabel, name, note, itemId, stepIndexes, componentRecipeId, choosable}]}`. PUT erstatter trin og ingredienser i én transaktion. `stepIndexes` er de trin, ingrediensen bruges i (0 = første, tom eller udeladt = intet trin, stigende i svarene); et index uden for `steps` (eller null) giver 400 ved `ingredients[i].stepIndexes`, og samme index to gange tæller som ét. Tidligere hed feltet `stepIndex` (ét tal), og det læses ikke længere. En `componentRecipeId` fra en anden husstand, retten selv, to gange eller to niveauer giver 400 ved feltet. `choosable` (trin 7d) skal stå på hver ingrediens: mangler det (eller er null), afvises hele opskriften med "Siden er forældet. Kopiér teksten, og genindlæs siden." (som `stepIndex`), så en side åbnet før trin 7d ikke stille gør en "vælg selv"-gruppe almindelig. `choosable: true` uden gruppe, eller forskellig på linjer med samme gruppenavn, giver 400 ved `ingredients[i].choosable`. En gruppe med én linje må godt være "vælg selv" (linjen er valgfri), og en del-opskriftslinje må stå i en. Fra trin 7e tæller kun dagens valg i gruppen på indkøbslisten.
- `PATCH /api/recipes/{id}/favorite`, `DELETE /api/recipes/{id}` (409 `{message}` med retterne, hvis opskriften bruges som del-opskrift)
- `PUT /api/recipes/{id}/image` (multipart, feltet `image`) → 200 `{imageVersion}`, 413 hvis filen er for stor, og 415 eller 400 hvis den er ugyldig
- `GET /api/recipes/{id}/image?v=` → `image/jpeg` med `Cache-Control: private, max-age=31536000, immutable` og `X-Content-Type-Options: nosniff`. Et fremmed id eller intet billede giver 404.
- `DELETE /api/recipes/{id}/image` → 204
- `GET /api/weeks/{weekStart}` (tomt skelet, hvis ugen ikke findes). Fra trin 7e har hver dag `adjusted` og `needsChoice` (kun på dage med egen ret; false på restedage og ude)
- `GET /api/weeks/{weekStart}/days/{dayOfWeek}` (trin 7e) → `{dayOfWeek, date, persons, recipe|null, leftoversFromDay|null, leftoverDays, totalPersons|null, adjusted, needsChoice, ingredients:[{ingredientId|null, group, rawText, name, itemId, itemName, isStaple, amountMin, amount, unit, unitLabel, note, componentRecipeId, choosable, counts, chosen, removed, changed, added, originalAmountMin, originalAmount}], adjustments:[{kind, group, name, text, itemId, amountMin, amount, unit, unitLabel, note, forPersons, stale}]}`. `ingredients` er alle opskriftens linjer med dagens markeringer og derefter de tilføjede, med mængder til `totalPersons`; `original…` er opskriftens mængde ved en rettet linje. `adjustments` er de gemte ændringer uskaleret. En restedag viser kildedagens ret og tilpasning. En dag, der ikke er hjemme (også en uge, der ikke findes), giver 404
- `PUT /api/weeks/{weekStart}/days/{dayOfWeek}` `{persons, recipeId|null, leftoversFromDay|null, adjustments?, adjustmentsForRecipeId?}` og `DELETE` på samme sti (ikke hjemme). Begge genberegner listen. `adjustments` (trin 7e) erstatter dagens tilpasning: `[{kind: "CHOOSE"|"REMOVE", ingredientId}, {kind: "CHANGE", ingredientId, amountText, forPersons}, {kind: "ADD", text, forPersons, itemId?}]`. Højst 100 ændringer. Udeladt = uændret (en side fra før trin 7e sender det aldrig), `[]` fjerner (og ændrer ingenting på en dag uden egen ret, også når samme PUT fjerner retten eller sætter rester), `null` giver 400. `adjustmentsForRecipeId` (valgfri) er retten, arket tilpassede; er det ikke dagens ret, giver PUT 409 "Dagen har fået en anden ret, mens du tilpassede. Tjek dagen, og gem igen.", så fx kun tilføjede linjer ikke lander på en anden ret. Beholder dagen sin ret, læses den uden lås og låses (FOR SHARE) før ugen; har dagen skiftet ret, når låsene er taget, giver det 409 "Dagen er ændret, mens du tilpassede. Prøv igen." `amountText` læses som parserens mængde ("200", "1,5", "½", "3-4") i linjens egen enhed; `text` tolkes som i formularen (én vare pr. linje, alle linjer med ét katalogopslag), og uden `itemId` kobles varen som i formularen. En del-opskrift giver 400 "Tilføj del-opskrifter i opskriften.", og navn eller note over 100 tegn eller ord over 20 giver 400 ved `adjustments[i].text`. Skifter dagen ret uden `adjustments`, slettes tilpasningen; med, gælder den den nye ret. Fejl: en vare fra en anden husstand 400 (`adjustments[i].itemId`), CHOOSE uden for en "vælg selv"-gruppe, CHANGE på en linje uden mængde, samme linje rettet to gange eller både fjernet og rettet 400 ved linjen, ændringer på en restedag eller dag uden ret 400 (`adjustments`), og et `ingredientId`, der ikke er i dagens ret (en ældre udgave af opskriften), 409 "<ret> er ændret, mens du tilpassede. Tjek linjerne, og gem igen."
- `GET /api/weeks/{weekStart}/shopping-list?sinceRevision=n` → 204 eller hele listen grupperet pr. afdeling. Hver linje har `amountText`, `packages`, `packageLabel`, `recipeNames`, `status`, `needsRecheck` og `updatedBy` (initialer)
- `POST /api/weeks/{weekStart}/shopping-list/regenerate`
- `POST /api/weeks/{weekStart}/shopping-list/lines` `{text, itemId?, departmentId?}`
- `PATCH /api/shopping-list-lines/{id}` `{status}` → 200 (seneste tryk vinder)
- `DELETE /api/shopping-list-lines/{id}` (kun manuelle linjer)

## 3. Byggeplan

Ét trin ad gangen. Hvert trin svarer til ½-1 aftens arbejde.

| #   | Trin                                                                                                                                                                                                                                                                 | Agent                                 | Færdig når                                                                                                                                          |
| --- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------- |
| 0a  | Ugeplan i retning B (Tavlen)                                                                                                                                                                                                                                         | designer                              | ✅ Valgt 5. nov.                                                                                                                                     |
| 0b  | Opskrift, formular og indkøbsliste i Tavlens stil (`design/v1b/`)                                                                                                                                                                                                    | designer                              | ✅ Godkendt 5. nov.                                                                                                                                  |
| 1   | Skelet: pom.xml, Dockerfile, compose, `.env.example` og schema.sql med household, app_user og department                                                                                                                                                             | developer                             | ✅ Færdig 5. nov. (`217e182`): `docker compose up --build` starter, og skemaet valideres                                                             |
| 2   | Login og husstand: Clerk-genbrug, medlemsliste fra `.env`, login-side og `/api/me`                                                                                                                                                                                   | developer → code-reviewer             | ✅ Færdig 5. nov. (`c9e21d6`): I kan begge logge ind, og en tredje bruger får 403                                                                    |
| 3   | Varekatalog: afdelinger og varer, side til opret/ret og afdelingsrækkefølge                                                                                                                                                                                          | developer                             | ✅ Færdig 5. nov. (`bb1a58e`): Varer kan oprettes og rettes på mobilen                                                                               |
| 4a  | Ingrediensparser (regel 1-7) med alias-match                                                                                                                                                                                                                         | developer → qa-tester                 | ✅ Færdig 5. nov. (`abb4023`): Alle ingredienslinjer i testtabellen består som unit tests                                                            |
| 4b  | Trinparser og automatisk kobling (regel 8-11)                                                                                                                                                                                                                        | developer → qa-tester                 | ✅ Færdig 6. nov.: Testene for trin og kobling består med en opdigtet ret                                                                            |
| 5   | Opskrifter, backend: CRUD med trin, grupper, interval, label, tips og `step_id`, favorit, URL-validering og ukendte linjer tilladt                                                                                                                                   | developer                             | ✅ Færdig 6. nov.: API'et virker i `http/requests.http`. En ugyldig `stepIndex` giver 400, og fremmede id'er giver 404                               |
| 6a  | Opskrifter, frontend: liste, søgning, favoritter og visning med grupper, trin med egne skalerede mængder og tips                                                                                                                                                     | developer                             | ✅ Færdig 8. nov.: Opskriften kan følges på mobilen uden at scrolle tilbage til ingredienslisten                                                     |
| 6b  | Opskriftsformular: tre felter → parse → forhåndsvisning, hvor ukendte varer kobles eller oprettes. Titel-reglen "\| 4 personer"                                                                                                                                      | developer                             | ✅ Færdig 8. nov.: En opskrift med grupper kan tastes ind på under 3 minutter på mobilen                                                                               |
| 6c  | Ret koblinger til trin i forhåndsvisningen. Når en opskrift rettes, beholdes manuelle koblinger på trin, hvis tekst er uændret                                                                                                                                       | developer                             | ✅ Færdig 8. nov.: En forkert kobling kan rettes med to tryk, og rettelsen overlever gem og genåbning                                                                  |
| 6d  | Billede, backend: `recipe_image`, de tre endpoints, validering og omkodning                                                                                                                                                                                          | developer → code-reviewer             | ✅ Færdig 9. nov.: PNG eller tekst forklædt som JPEG giver 415, over 1 MB giver 413, over 1600 px giver 400, fremmed id giver 404, og det gemte billede har ingen EXIF |
| 6e  | Billede, frontend: tag eller vælg billede, skalér i browseren, vis via blob, erstat eller slet                                                                                                                                                                       | developer                             | ✅ Færdig 9. nov.: Et telefonbillede vises på retten og i listen og er under 400 KB. Retter uden billede ser ud som i designet                                         |
| 6f  | Kogetilstand: designeren skitserer skærmen i Tavlens stil, derefter ▶ Start på opskriften, ét trin ad gangen med egne skalerede ingredienser, swipe/Næste/Tilbage, "trin 2 af 5", Wake Lock og tips til sidst. Kun frontend, data kommer fra `GET /api/recipes/{id}` | designer → developer                  | ✅ Færdig 9. nov.: En opskrift kan laves fra start til slut på telefonen uden at forlade kogetilstanden, og skærmen slukker ikke undervejs                             |
| 6g  | Indsæt hele teksten: ét felt i formularen, parseren springer intro over, finder navn ("NAVN – 4 personer", STORE BOGSTAVER) og portioner ("3 personer | 40 minutter"), ingredienser efter overskrift eller som blok af korte linjer, trin som nummererede linjer eller afsnit, tips efter sidste nummererede trin, og fjerner "-"-punkter, hashtags og @-navne. Lærer "tbsps" og "cloves". Forhåndsvisningen viser opdelingen, så den kan rettes| developer → qa-tester                 | ✅ Færdig 9. nov.: Tre opdigtede tekster med samme opbygning som de rigtige TikTok-eksempler (overskrifter og numre, ingen overskrifter og afsnit, engelsk med grupper og "-") giver de rigtige ingredienser og trin, og kun navnet skal skrives, hvor det mangler|
| 7a  | Ugeplan, backend med restereglerne og standardantal personer                                                                                                                                                                                                         | developer → qa-tester                 | ✅ Færdig 9. nov.: Tests for gyldige og ugyldige rester består                                                                                                         |
| 7b  | Ugeplan, frontend i Tavlens stil (serif skiftes til Newsreader): ugeskift, ark med hjemme/ude, personer, rester og ret-vælger med billeder                                                                                                                           | developer                             | ✅ Færdig 10. nov.: En uge med en restedag og en ude-dag gemmes og vises korrekt, med og uden billeder                                                                  |
| 8   | Listeberegning: skalering, rester, intervaller (den høje værdi), konvertering, summering, pakker, `unit_label`, basisvarer, ukendte varer og "fra hvilke retter"                                                                                                     | developer → qa-tester                 | ✅ Færdig 11. nov.: Unit tests dækker alle regler ovenfor, også "3-4 andelår" giver 4, "3 fed hvidløg" giver "3 fed" og 1 pakke, og vand kommer ikke på listen          |
| 9   | Liste-persistens: sammenfletning, revision, PATCH og manuelle linjer                                                                                                                                                                                                 | developer → qa-tester → code-reviewer | ✅ Færdig 11. nov.: En afkrydsning overlever en planændring, og to samtidige PATCH på forskellige linjer gemmes begge                                                   |
| 10  | Liste, frontend: afdelinger, rund knap med "I butikken / Derhjemme", "Klaret" med "Flyt tilbage", manuelle linjer og polling                                                                                                                                         | developer → qa-tester                 | ✅ Færdig 11. nov.: To browsere krydser af samtidig, og begge ser alt inden for få sekunder                                                                             |
| 6h  | Del-opskrifter, backend: `component_recipe_id` (schema.sql og migration), "portion" i parseren og match på husstandens opskriftsnavne, validering (husstand, ét niveau, selvreference), `components` i GET, 409 ved sletning af en brugt del-opskrift og udvidelse i listeberegningen | developer → qa-tester → code-reviewer | ✅ Færdig 13. nov.: Migrationen kører to gange på dev-databasen uden fejl og uden tab. "1 portion guacamole" i en ret til 2 med rester (4 personer) giver 2 × guacamolens ingredienser på listen uden basisvarer, og fremmed opskrift, to niveauer og sletning af en brugt del-opskrift giver 400, 400 og 409 |
| 6i  | Del-opskrifter, frontend: forhåndsvisningen viser "Del-opskrift: Guacamole", hjælpetekst i formularen, del-opskriften som gruppe med link på opskriften, og dens trin sat ind med etiket på opskriften og i kogetilstanden | designer (kort) → developer → qa-tester | ✅ Færdig 14. nov.: En ret med "1 portion peanutsauce" kan tastes ind, vises med saucens skalerede ingredienser og trin og laves fra start til slut i kogetilstanden på en 360 px-skærm |
| 10b | Timer i kogetilstanden: find tider i trinteksten (parser med tests), tryk starter en nedtælling, flere timere ad gangen, vises i bjælken, vibration og lyd, når tiden er gået                                                                                        | developer → qa-tester                 | ✅ Færdig 14. nov.: En tid i et trin kan startes med ét tryk, tæller rigtigt ned, også efter trinskift, og giver besked, når den er færdig |
| 11a | Deploy: VPS (kun SSH-nøgler, firewall 22/80/443), prod-compose, Caddy og Clerk-produktion                                                                                                                                                                            | developer → code-reviewer             | ✅ Færdig 17. nov.: Appen kører på HTTPS på en telefon |
| 11b | Backup: natlig `pg_dump -Fc`, kryptering, upload, 14 dages opbevaring og gendannelsestest                                                                                                                                                                            | developer → code-reviewer             | ✅ Færdig 17. nov.: En backup med et billede er gendannet lokalt, og billedet vises |
| 12  | PWA: manifest, ikoner og en service worker, der kun cacher app-skallen                                                                                                                                                                                               | developer                             | ✅ Færdig 17. nov.: Appen kan installeres på hjemmeskærmen |
| 7c  | Skitse i Tavlens stil: arkets "Vælg fyld" (afkrydsning), faste valg som chips og "Gem som …", "Tilpas til i dag" (ret mængde, fjern med fortryd, + tilføj, "findes ikke længere"), dagens mærke "tilpasset"/"vælg fyld", vælg-selv-knap på gruppen i formularen og beskeden "Tilpasset til mandag" på opskriften | designer | ✅ Færdig 18. nov.: Skitsen er godkendt (`design/v1b/tilpas-dag.html` og `tilpas-dag-spec.md`) |
| 7d  | "Vælg selv"-grupper: `choosable` (schema og migration), "(vælg)"-overskrift i parseren, DTO, validator, genåbning i formularen, knap i forhåndsvisningen og mærke på opskriften | developer → qa-tester | ✅ Færdig 18. nov.: "Fyld (vælg):" gemmes, åbnes igen uændret og vises med mærket |
| 7e  | Dagens tilpasning, backend: `recipe_adjustment`, beregning af dagens ingredienser, `adjustments` i PUT dag, nulstilling ved skift af ret, oprydning ved sletning, listeberegning, `adjusted`/`needsChoice` i ugen | developer → qa-tester → code-reviewer | Testpizza til 4 portioner med 500 g skinke, mandag 2 personer plus rester tirsdag 2: skinke og champignon valgt og skinke rettet til 200 g til 2 personer giver 400 g skinke og ingen ananas. En fjernet linje er væk, "1 dåse majs" til 2 personer giver 2 dåser, skift af ret sletter tilpasningen, og fremmed vare/gammelt id/fremmed dag giver 400/409/404 |
| 7f  | Opskrift fra dagen: GET dagens opskrift, `?dato=` på opskrift.html, besked og kogetilstand | developer → qa-tester | Pizza åbnet fra mandag viser kun det valgte fyld, trinnet har "200 g" i fed, og kogetilstanden viser det samme. Åbnet fra restedagen vises kildedagens version |
| 7g  | Tavlens ark: "Vælg fyld", "Tilpas til i dag", mærke på dagen og ét Gem | developer → qa-tester | En pizzadag kan få fyld og en rettet mængde på en 360 px-skærm, og listen passer inden for få sekunder i den andens browser |
| 7h  | Faste valg: migration, endpoints, chips, "Gem som …" og slet | developer → qa-tester | "Vores sædvanlige pizza" gemmes fra en dag og vælges på en ny dag med ét tryk. Skaleringen passer ved 3 personer, og en fjernet ingrediens vises som "findes ikke længere" |
| 13  | Afslutning: README og gennemgang for OWASP og privatliv i kode, seed, historik og billed-upload                                                                                                                                                                      | code-reviewer → developer             | Intet personligt i repoet. Upload med GPS bliver renset (tjekket med `exiftool`), og README er opdateret                                            |

**Rækkefølge:**

- 0b kan køre samtidig med trin 1-5.
- 4b bruger navnene fra 4a.
- 6d kan bygges samtidig med 6a-6c.
- Appen kan bruges i Netto efter trin 11.
- Trin 12 er lille og kan flyttes før trin 11.
- Bliver tiden knap, kan billedet (6d-6e) skubbes til efter deploy. Retterne vises så som farveflader, og det er en del af designet.

## 4. Risici og åbne punkter

**Sikkerhed**

- Filtrér alle opslag på husstand, også underressourcer. Test, at fremmede id'er giver 404.
- `source_url` må kun være http(s). Frontenden bruger `textContent`, aldrig `innerHTML`. Det gælder også trintekst og tips, og mængderne i fed skrift bygges med DOM-elementer.
- Billed-upload er den største angrebsflade. Derfor skal 6d gennem code-reviewer.
- Sæt Clerk til invite-only (restricted), og opret de to brugere manuelt.
- Service workeren må aldrig cache API-svar eller billeder.

**Privatliv**

- Dev-seed med opdigtede data ligger i `database/seed-dev.sql`. Den bruges kun lokalt.
- Clerk-id'er kommer kun fra `.env`.
- Billeder renses for EXIF og GPS i både browser og server.
- Backups er krypterede og ligger aldrig i repoet. Referencebillederne i `design/references/` er git-ignorerede.

**Afrunding:** `persons/servings` kan give 2,000001 og dermed én pakke for meget. Derfor rundes der til 3 decimaler før `ceil`.

**Til trin 6b (fra code-review af trin 5):**

- "Gem" slås fra, mens der gemmes. Ellers giver et dobbelttryk på POST to ens opskrifter.
- Forhåndsvisningen tillader længere tekst end gem. Formularen skal derfor kunne vise feltfejl som `steps[i].text`, `ingredients[i].rawText` og `ingredients[i].name` (fx "1 cup" uden navn) ved den rigtige linje.
- En ugyldig enum-værdi i JSON giver feltet `unit` uden linjenummer. Det sker ikke i praksis, fordi frontenden sender værdier fra parse-svaret.
- NUL-tegn i tekstfelter giver en misvisende 409. Det kan rettes ved at fjerne kontroltegn i DTO'erne.

**Til trin 6c (fra review af trin 6b):**

- Kendte kanttilfælde i parseren, som ikke er rettet endnu: "0 g", "2 x 0 g" og "4-3" (laveste værdi over højeste).
- Kendte grænser ved "Indsæt hele teksten" (trin 6g), som ikke rettes i v1:
  - En tekst på én linje uden linjeskift (fx "Ingredienser: 2 dåser tomater - 1 løg - … Sådan gør du: …") deles ikke op. Hele teksten bliver ét trin, og felterne skal rettes i hånden.
  - Engelsk gruppekobling: "Combine your sauce ingredients" kobler ikke hele gruppen "Sauce" (regel 11 kender kun danske bøjninger og "til"/"alle"/"øvrige"), og "pepper" matcher "peppers", fordi "-s" tæller som bøjning.
  - Linjer under en generisk gruppe ("Other Ingredients:", "Andet:") flyttes øverst i ingredienslisten, fordi en linje under en gruppe ellers hører til den (regel 1). Rækkefølgen ændres derfor.
  - "og"-reglen kan dele et navn uden mængde, der ikke står i kataloget ("Mac and cheese" deles, hvis den ikke er en vare).

**Til trin 11a (fra review af trin 6d):**

- Sæt `request_body { max_size 2MB }` i Caddy, så store uploads afvises ved døren og ikke når appen.
- Hold base-imaget (`eclipse-temurin:21-jre`) opdateret, fx ved at bygge igen hver måned. ImageIO afkoder billeder fra brugerne, og fejl i JDK'ens billedkode rettes kun ved nye versioner.

**Automatisk kobling** rammer ikke altid rigtigt. Det vigtige er, at den er hurtig at rette. Derfor er "færdig når" i 6c den test, der tæller.

**Skal afgøres**

- Domæne. Clerks produktionsinstans kræver DNS-records på jeres eget domæne.
- Skal rester kunne gå fra søndag til mandag i ugen efter? I v1 kun inden for samme uge.
- Holder reglen "mindst 1 pakke", når enheden ikke kan omregnes?

**Bevidst udskudt**

- v2: priser og budget, pris pr. portion, "sidst lavet" og forslag, oplæsning i kogetilstanden (timeren er flyttet til v1, trin 10b), gram pr. stk, afkrydsning uden net.
- v2: tal i trinteksten skaleres ikke, kun de koblede ingredienser. Det skal stå i UI'et.
- v2: ental og flertal ved skalering (fx `name_singular` på varen), et "ikke indkøb"-flag pr. linje, valg mellem alternativer på listen (v1 køber det første), flere billeder pr. ret og opdeling i trin ved punktum.
- v3: forside med flere moduler, import fra URL og AI-forslag.
