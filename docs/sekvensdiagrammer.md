# Sekvensdiagrammer

Hvad der sker, trin for trin, i de vigtigste flows. Nr. 1-7 er bygget (nr. 4: backend i trin 9, telefonen i trin 10). Se [[arkitektur]] og [[klassediagram]].

## 1. Log ind og hent "Hej A" (bygget, trin 2)

```mermaid
sequenceDiagram
    actor M as Medlem
    participant B as Browser (app.js, clerk.js)
    participant C as Clerk
    participant S as Spring Security
    participant Me as MeController
    participant CH as CurrentHousehold
    participant DB as PostgreSQL

    M->>B: Åbner RRhub
    B->>S: GET /api/clerk-config
    S-->>B: {publishableKey}
    B->>C: Indlæs Clerk og tjek session
    alt Ikke logget ind
        B-->>M: Vis login.html
        M->>C: E-mail og kode
        C-->>B: Session
    end
    B->>C: getToken()
    C-->>B: JWT
    B->>S: GET /api/me (Bearer JWT)
    S->>C: Henter nøgler (JWKS, caches)
    S->>S: Tjek signatur, iss, exp og azp
    alt Ugyldigt token
        S-->>B: 401
    else Sub ikke i HOUSEHOLD_MEMBERS
        S-->>B: 403, "ingen adgang"
    else Medlem (ROLE_MEMBER)
        S->>Me: me()
        Me->>CH: currentUser()
        CH->>DB: Find app_user ud fra sub
        DB-->>CH: AppUser + husstand
        Me-->>B: {initials, householdName, defaultPersons}
        B-->>M: "Hej A"
    end
```

## 2. Tilføj alternativt navn (bygget, trin 3)

Viser reglen om, at et ord kun må pege på én vare.

```mermaid
sequenceDiagram
    actor M as Medlem
    participant B as varer.js
    participant IC as ItemController
    participant IS as ItemService
    participant IR as ItemRepository
    participant AR as ItemAliasRepository

    M->>B: Skriver "pasta" på Spaghetti
    B->>IC: POST /api/items/7/aliases {alias: "pasta"}
    IC->>IS: addAlias(7, "pasta")
    IS->>IR: findByIdAndHouseholdId(7, husstand)
    alt Varen findes ikke i husstanden
        IS-->>B: 404
    end
    IS->>IR: findByName(husstand, "pasta")
    alt En anden vare hedder "pasta"
        IS-->>B: 409 "pasta er allerede navnet på varen Pasta"
        B-->>M: Fejl vises ved feltet
    end
    IS->>AR: existsByAlias(husstand, "pasta")
    alt Aliasset findes allerede
        IS-->>B: 409
    end
    IS->>AR: saveAndFlush(alias)
    IS-->>IC: ItemAlias
    IC-->>B: 201 {id, alias}
    B-->>M: Ny chip "pasta"
```

## 3. Tolk ingredienstekst (parser bygget i trin 4a, endpoint kommer i trin 6b)

```mermaid
sequenceDiagram
    participant F as Opskriftsformular (trin 6b)
    participant PS as IngredientParseService
    participant IR as ItemRepository
    participant P as IngredientParser
    participant MA as CatalogItemMatcher

    F->>PS: parse("Agurkesalat:\n1,5 agurk\n2 spsk soya")
    PS->>PS: checkSize (højst 10.000 tegn / 200 linjer)
    PS->>IR: findAllWithAliases(husstand)
    IR-->>PS: Varer med alternative navne
    PS->>MA: new CatalogItemMatcher(navne + aliasser)
    PS->>P: new IngredientParser(matcher).parse(tekst)
    loop For hver linje
        P->>P: Gruppe? Live Text? Del ved "+"
        P->>P: Mængde, interval, enhed, ca./evt.
        P->>MA: longestPrefixMatch(ord)
        MA-->>P: Vare eller ingenting
    end
    P-->>PS: List<ParsedIngredient>
    PS-->>F: Forhåndsvisning: grupper, mængder, ukendte varer
```

## 3b. Indsæt hele teksten (bygget, trin 6g)

Hele teksten (fx fra TikTok) deles først i felterne, og derefter tolkes felterne præcis som når de tastes ind. Så kan opdelingen rettes i felterne, før der gemmes.

```mermaid
sequenceDiagram
    participant F as Opskriftsformular (ny opskrift)
    participant C as RecipeController
    participant S as RecipeTextSplitter
    participant PS as RecipeParseService

    F->>C: POST /api/recipes/split {text}
    C->>C: @Valid: ikke tom, højst 20.000 tegn, kontroltegn fjernet
    C->>S: split(text) (via RecipeService og RecipeParseService)
    S->>S: Fjern hashtags og @-navne, find ingredienser (overskrift eller blok)
    S->>S: Navn, portioner og intro før ingredienserne
    S->>S: Trin (numre eller afsnit) og tips efter sidste nummererede trin
    S-->>C: RecipeTextParts
    C-->>F: {name, servings, ingredientsText, stepsText, notes, skippedLines}
    F->>F: Udfyld navn, portioner, ingredienser, fremgangsmåde og tips
    F->>C: POST /api/recipes/parse {name, ingredientsText, stepsText}
    C->>PS: parse(...)
    PS-->>F: Forhåndsvisning (som i trin 6b)
    F->>F: Uden navn: fokus på navnefeltet. Intro-linjer kan foldes ud
```

## 4. Kryds af i butikken (bygget, trin 9 og 10)

Ved afkrydsning af samme vare vinder det seneste tryk, og listen hentes igen hvert 4. sekund. Telefonen viser trykket med det samme og holder det oven på hentninger, til en hentning, der startede efter svaret på `PATCH`, har bekræftet det (`createTapTracker` i `js/shopping-list.js`). Krydser A og B forskellige varer af på samme tid, venter den ene på listens lås, og begge gemmes.

```mermaid
sequenceDiagram
    actor A as Medlem A (i Netto)
    actor Bm as Medlem B (derhjemme)
    participant TA as Telefon A
    participant TB as Telefon B
    participant API as Spring Boot
    participant DB as PostgreSQL

    A->>TA: Trykker "Købt" på Løg
    TA-->>A: Løg flyttes straks til "Klaret" (fejler kaldet, rulles det tilbage)
    TA->>API: PATCH /api/shopping-list-lines/12 {status: BOUGHT}
    API->>DB: Find listens id for linje 12 i A's husstand (ellers 404)
    API->>DB: SELECT shopping_list ... FOR UPDATE (venter, hvis B eller en genberegning ændrer listen)
    API->>DB: Hent linje 12 (slettet imens: 404), status BOUGHT, updated_by = A, needs_recheck = false
    API->>DB: revision + 1 (samme transaktion)
    API-->>TA: 200 med linjen
    loop Hvert 4. sekund (pause når fanen er skjult)
        TB->>API: GET .../shopping-list?sinceRevision=41
        alt Intet nyt
            API-->>TB: 204
        else Ny revision 42
            API-->>TB: Hele listen
            TB-->>Bm: Løg flyttes til "Klaret", "Købt af A"
        end
    end
```

## 5. Gem et billede på en ret (backend bygget i trin 6d, browserdelen kommer i trin 6e)

Serveren stoler ikke på browseren: den ser kun på filens indhold og gemmer altid en ny JPEG.

```mermaid
sequenceDiagram
    actor M as Medlem
    participant B as Browser
    participant S as Spring (Security + multipart)
    participant IC as RecipeImageController
    participant IS as RecipeImageService
    participant J as JpegSanitizer
    participant ST as RecipeImageStore
    participant DB as PostgreSQL

    M->>B: Tager eller vælger et billede
    B->>B: Tegner det på et canvas, højst 1200 px, JPEG 0,8 (trin 6e)
    B->>S: PUT /api/recipes/3/image (multipart "image", Bearer JWT)
    alt Over 1 MB
        S-->>B: 413
    end
    S->>IC: replace(3, fil)
    IC->>IS: replace(3, bytes)
    IS->>DB: existsByIdAndHouseholdId(3, husstand)
    alt Fremmed id
        IS-->>B: 404 (intet afkodes)
    end
    IS->>J: sanitize(bytes), uden transaktion
    J->>J: JPEG-signatur FF D8 FF?
    alt Ikke en JPEG (PNG, tekst)
        J-->>B: 415
    end
    J->>J: Gennemgå markørerne: højst 32 scans, 1 SOF, højst 4 kanaler
    alt For kompleks (CPU-bombe)
        J-->>B: 415
    end
    J->>J: Vent på en af 2 pladser (højst 5 s)
    alt Ingen ledig plads
        J-->>B: 503, Retry-After: 5
    end
    J->>J: Læs bredde og højde fra headeren (afkoder ikke)
    alt En side over 1600 px (fx en dekompressionsbombe)
        J-->>B: 400
    end
    J->>J: Afkod med ImageIO
    alt Kan ikke læses (afkortet, ukendt JPEG-variant)
        J-->>B: 415
    end
    J->>J: Skriv pixlerne som ny JPEG (uden EXIF, GPS og data efter slutmarkøren)
    J-->>IS: CleanJpeg(data, width, height)
    IS->>ST: save(...) i en kort transaktion
    ST->>DB: SELECT recipe ... FOR UPDATE (husstand)
    alt Slettet imens
        ST-->>B: 404
    end
    ST->>DB: INSERT recipe_image ... ON CONFLICT DO UPDATE
    ST->>DB: UPDATE recipe SET image_updated_at (ved commit)
    IC-->>B: 200 {imageVersion}
    B->>S: GET /api/recipes/3/image?v=imageVersion (Bearer JWT)
    alt v er den nuværende version
        S-->>B: image/jpeg, private, max-age=31536000, immutable, nosniff
    else Uden v eller gammel v
        S-->>B: image/jpeg, private, no-cache, nosniff
    end
```

## 6. Sæt en dag til rester (bygget i trin 7a og 7b)

To kan planlægge samme uge på én gang. Låsen på ugen gør, at ændringerne kommer efter hinanden, og den sidste vinder pr. dag.

```mermaid
sequenceDiagram
    participant T as Tavlen
    participant C as WeekPlanController
    participant S as WeekPlanService
    participant DB as PostgreSQL

    T->>C: PUT /api/weeks/2026-11-09/days/3 {persons: 2, leftoversFromDay: 1}
    C->>C: @Valid (personer 1-20, dag 1-7), WeekPath: mandag og dag 1-7, ellers 400
    C->>S: setDay(weekStart, 3, request)
    S->>S: Ikke både ret og rester, rester kun fra en tidligere dag (ellers 400)
    Note over S,DB: Med recipeId låses retten først (SELECT recipe ... FOR SHARE), ligesom sletning låser ret før dage
    S->>DB: INSERT week_plan ... ON CONFLICT DO NOTHING (ugen oprettes første gang)
    S->>DB: SELECT week_plan ... FOR UPDATE (venter, hvis den anden gemmer i samme uge)
    S->>DB: SELECT plan_meal ... FOR UPDATE (ugens dage)
    S->>S: Mandag skal være hjemme, have en ret og ikke selv være rester (ellers 400)
    S->>DB: INSERT/UPDATE plan_meal (onsdag: leftovers_from_id = mandag). Felter, der ikke er sendt, beholdes
    S->>S: Genberegn indkøbslisten i samme transaktion (se nr. 7)
    S->>DB: SELECT plan_meal join fetch recipe (svaret i én forespørgsel)
    S-->>C: WeekResponse (7 dage)
    C-->>T: 200, mandag har leftoverDays [3] og totalPersons = mandagens + onsdagens personer
```

Sættes mandag senere til ude (`DELETE .../days/1`), eller får den ingen ret eller bliver selv rester, bliver onsdag tom (hjemme, intet valgt). Får mandag bare en anden ret, spiser onsdag rester af den nye ret.

Tavlen (trin 7b) sender kun de felter, brugeren har ændret, siden arket blev åbnet (fx kun `{"leftoversFromDay": 1}`, når personerne er de samme), og tegner bagefter hele ugen ud fra svaret. Er svaret 400, fordi den anden lige har ændret kildedagen, vises fejlen i arket, og ugen hentes igen.

## 7. Planen ændres efter afkrydsning (bygget, trin 9)

B har krydset dåsetomater af som "Har vi". A lægger en ret mere ind i ugen, som også skal bruge tomater.

```mermaid
sequenceDiagram
    participant T as Tavlen (A)
    participant W as WeekPlanService
    participant L as ShoppingListService
    participant Calc as ShoppingListCalculator
    participant M as ShoppingListMerger
    participant DB as PostgreSQL

    T->>W: PUT /api/weeks/2026-11-09/days/2 {recipeId: 8}
    W->>DB: Ret FOR SHARE, uge FOR UPDATE, dage FOR UPDATE, gem dagen
    W->>L: recalculate(uge) i samme transaktion
    L->>DB: Ugens dage med retter, ingredienser, varer og afdelinger (én forespørgsel)
    L->>Calc: calculate(dage, Kolonial)
    Calc-->>L: Linjer pr. vare: tomater 800 g = 2 dåser
    L->>DB: INSERT shopping_list ... ON CONFLICT DO NOTHING, derefter SELECT ... FOR UPDATE
    L->>DB: Listens linjer
    L->>M: merge(liste, linjer, beregning)
    M->>M: Tomater: 1 til 2 dåser på en HAVE-linje, så OPEN og needs_recheck
    M->>M: Varer, planen ikke længere bruger: slettes. Manuelle linjer: røres ikke
    M-->>L: Nye, ændrede og slettede linjer
    L->>DB: INSERT/UPDATE/DELETE shopping_list_line, revision + 1, hvis noget er ændret
    W-->>T: 200 med ugen
    Note over DB: Næste polling fra B med den gamle revision får hele listen: tomater er tilbage med "ændret"
```

Var tomaterne stadig 1 dåse (fx 300 g i stedet for 400 g), var linjen blevet ved med at stå som "Har vi" med den nye mængde. "Opdater liste" (`POST .../shopping-list/regenerate`) låser ugen og gør derefter det samme fra `recalculate`, og bruges, når en opskrift eller vare er ændret, fordi de ikke selv genberegner listerne.
