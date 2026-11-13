# Domænemodel

Domænemodellen viser begreberne i Madplan, som brugerne taler om dem, uden tekniske detaljer. Den dækker hele version 1. Det, der ikke er bygget endnu, er markeret med *(planlagt)*.

Se også [[er-diagram]] for databasen og [[klassediagram]] for Java-koden.

```mermaid
classDiagram
    direction LR

    class Husstand {
        navn
        standardantal personer
    }
    class Medlem {
        initialer
    }
    class Afdeling {
        navn
        rækkefølge
    }
    class Vare {
        navn
        enhed
        pakkestørrelse
        pakkeord
        basisvare?
    }
    class AlternativtNavn["Alternativt navn"] {
        navn
    }
    class Opskrift {
        navn
        portioner
        kilde-link
        tips
        favorit?
        billede
    }
    class Trin {
        nummer
        tekst
    }
    class Ingrediens {
        gruppe
        mængde (evt. interval)
        enhed / ord
        navn
        note
    }
    class Ugeplan {
        uge
    }
    class Maaltid["Måltid"] {
        ugedag
        personer
    }
    class Indkobsliste["Indkøbsliste"] {
        revision
    }
    class Linje["Indkøbslinje"] {
        mængde
        pakker
        status: åben / har vi / købt
        fra hvilke retter
    }

    Husstand "1" -- "1..*" Medlem : har
    Husstand "1" -- "*" Afdeling : sorterer efter
    Husstand "1" -- "*" Vare : kender
    Husstand "1" -- "*" Opskrift : samler
    Husstand "1" -- "*" Ugeplan : planlægger
    Afdeling "1" -- "*" Vare : indeholder
    Vare "1" -- "*" AlternativtNavn : kaldes også
    Opskrift "1" *-- "*" Trin : består af
    Opskrift "1" *-- "*" Ingrediens : bruger
    Ingrediens "*" --> "0..1" Vare : er
    Ingrediens "*" --> "0..1" Trin : bruges i
    Ingrediens "*" --> "0..1" Opskrift : del-opskrift
    Ugeplan "1" *-- "0..7" Maaltid : dage hjemme
    Maaltid "*" --> "0..1" Opskrift : laver
    Maaltid "0..1" --> "0..1" Maaltid : rester fra
    Ugeplan "1" -- "0..1" Indkobsliste : giver
    Indkobsliste "1" *-- "*" Linje : indeholder
    Linje "*" --> "0..1" Vare : af
    Linje "*" --> "0..1" Medlem : ændret af
```

## Status

| Begreb | Status |
|---|---|
| Husstand, Medlem, Afdeling | Bygget (trin 1-2) |
| Vare, Alternativt navn | Bygget (trin 3) |
| Ingrediens og trin som tekst → tolkning | Bygget (trin 4a-4b) |
| Opskrift, Trin | ✅ Bygget (trin 5-6f): API, liste, visning, formular, trinkoblinger, billede og kogetilstand |
| Billede | ✅ Bygget (trin 6d-6e) |
| Del-opskrift | Backend bygget (trin 6h): kobling, validering, `components` i API'et, 409 ved sletning og indkøbslisten. Visningen kommer i trin 6i |
| Ugeplan, Måltid, rester | Bygget (trin 7a og 7b): API med reglerne for rester og standardantal personer, og Tavlen |
| Indkøbsliste, Indkøbslinje | ✅ Bygget (trin 8-10): beregning, fletning, afkrydsning, manuelle linjer og skærmen med polling |

## Forretningsregler

- **Alt hører til husstanden.** Begge medlemmer ser og retter de samme varer, opskrifter, planer og lister.
- **Et ord peger på højst én vare.** Et alternativt navn må ikke være en anden vares navn og omvendt.
- **En ingrediens kan være ukendt.** Hvis den ikke er koblet til en vare, kommer den på listen som fri tekst under Kolonial.
- **Basisvarer** (salt, olie, vand) kommer aldrig automatisk på indkøbslisten.
- **Rester:** et måltid kan være "rester fra" en tidligere dag i samme uge, som selv har en ret og ikke er rester. Det giver ingen varer, og kildedagens ret laves til flere personer (egne + restedagenes). Mister kildedagen sin ret, eller er man ude den dag, bliver restedagen tom. Rester fra søndag til mandag i ugen efter er ikke med i v1.
- **Hjemme eller ude:** en dag er hjemme, når den har et måltid, og ellers ude. En ny dag får husstandens standardantal personer.
- **Slettede opskrifter:** en ret kan slettes, selv om den står i en ugeplan. Dagen bliver tom.
- **Del-opskrifter:** en ingrediens kan være en anden opskrift ("1 portion guacamole"), så den kun skal skrives én gang. "1 portion" er hele del-opskriften lavet én gang til rettens portioner: mængde × gange × personer / rettens portioner. Kun ét niveau. En del-opskrift, der bruges, kan ikke slettes, og på indkøbslisten står kun rettens navn.
- **Kun aftensmad i v1.** Et måltid har en type, så frokost kan komme senere.
- **Indkøbslisten** laves ud fra ugeplanen. Ens varer lægges sammen, og der rundes op til hele pakker. Ved afkrydsning vinder det seneste tryk.

## Ordliste

| Ord | Betyder |
|---|---|
| Husstand | De to, der deler madplan. Al data tilhører husstanden. |
| Medlem | En bruger i husstanden, logget ind via Clerk. Vises kun med initialer. |
| Afdeling | Netto-afdeling, fx Frugt & grønt. Rækkefølgen kan ændres og styrer indkøbslisten. |
| Vare | En ting i varekataloget med enhed og pakkestørrelse, fx "Piskefløde, 2,5 dl". |
| Alternativt navn (alias) | Et andet ord for en vare, fx "fløde" for Piskefløde. Gør tolkningen klogere over tid. |
| Basisvare | En vare, I altid har hjemme, og som aldrig kommer automatisk på listen. |
| Enhed | g, kg, ml, dl, l, spsk, tsk, stk eller pakke. Kun samme slags kan omregnes. |
| Pakkeord / ord | Ord som "dåse" eller "fed", der vises, men ikke kan omregnes. |
| Ingrediens | En linje i en opskrift: mængde, enhed, navn og note. |
| Gruppe | Overskrift over ingredienser, fx "Agurkesalat". |
| Del-opskrift | En opskrift, der bruges som ingrediens i en anden, fx "1 portion guacamole". |
| Trin | Ét skridt i fremgangsmåden, som viser sine egne ingredienser. |
| Parser / tolkning | Den del af appen, der laver tekst som "2 dl fløde" om til mængde, enhed og vare. |
| Rester | En dag, der spiser af en tidligere dags ret. |
| Revision | Tæller på indkøbslisten, så telefonen ved, om der er nyt siden sidst. |
