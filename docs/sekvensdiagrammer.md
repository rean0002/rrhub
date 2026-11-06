# Sekvensdiagrammer

Hvad der sker, trin for trin, i de vigtigste flows. De første tre er bygget. Det sidste er planlagt. Se [[arkitektur]] og [[klassediagram]].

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

## 4. Kryds af i butikken (planlagt, trin 9-10)

Ved afkrydsning af samme vare vinder det seneste tryk, og listen hentes igen hvert 4. sekund.

```mermaid
sequenceDiagram
    actor A as Medlem A (i Netto)
    actor Bm as Medlem B (derhjemme)
    participant TA as Telefon A
    participant TB as Telefon B
    participant API as Spring Boot
    participant DB as PostgreSQL

    A->>TA: Trykker "Købt" på Løg
    TA->>API: PATCH /api/shopping-list-lines/12 {status: BOUGHT}
    API->>DB: Opdatér linje, updated_by = A, revision + 1 (én transaktion)
    API-->>TA: 200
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
