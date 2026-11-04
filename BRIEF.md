# RRhub: projektoplæg

**RRhub** er ét sted med vores egne små programmer. Det er én app med login, hvor hvert program er et modul. Det første modul er **Madplan**.

## Problemet

Hver søndag planlægger vi ugens mad sammen. Det tager længere tid, end det burde:

- Vi kan ikke huske alle de retter, vi godt kan lide, så vi ender tit med at lave det samme.
- Det tager tid at lave indkøbslisten og tjekke, hvad vi allerede har i køleskabet.
- Vi har et budget, som skal overholdes.
- Vi spiser ikke hjemme hver dag, så vi skal regne ud, hvor mange dage vi skal have mad til.
- Det er den ene af os, der laver maden. Den anden har ikke opskrifterne og kan ikke lave mad efter dem.

## Brugere

- **Kokken**: laver maden, kender opskrifterne og planlægger.
- **Indkøberen**: er med til at vælge retter og handler ind, måske på egen hånd.

Vi bruger den mest på **mobilen**, fx i Netto, men den skal også kunne åbnes på computeren. Vi skal kunne bruge den **samtidig**: den ene krydser af i butikken, mens den anden kigger med derhjemme.

## Mål

Søndagens planlægning skal tage få minutter:

1. Vælg hvilke dage vi spiser hjemme.
2. Klik retter ind fra vores egen opskriftsbank, eller tag imod et forslag.
3. Indkøbslisten laves automatisk og viser hvad ugen koster i forhold til budgettet.
4. Kryds af, hvad vi har i forvejen, og tag listen med i butikken.

## Funktioner

### Version 1: søndagen
- **Login** til os to (hver sin bruger).
- **Opskrifter**: navn, antal portioner, ingredienser med mængde og enhed, fremgangsmåde, link til kilden (TikTok eller en hjemmeside) og favorit (❤️). Ingredienser skal kunne skrives hurtigt som tekst, fx `2 dl fløde`, og så deler appen dem selv op.
- **Varekatalog**: hver vare har navn, kategori (Netto-afdeling), pakkestørrelse og enhed. Nogle varer kan markeres som **basisvarer** (salt, olie, krydderier), og de kommer ikke automatisk på listen.
- **Ugeplan**: vælg dage, sæt antal personer per dag og vælg en ret per dag.
- **Indkøbsliste**: laves automatisk ud fra ugeplanen. Ens varer lægges sammen, og listen sorteres efter Netto-afdeling. Man kan krydse af ("har vi" eller "købt"), tilføje ting manuelt, og listen opdaterer sig selv, når den anden krydser af.
- **Mobil først** og installerbar på hjemmeskærmen (PWA).

### Version 2: budget og hjælp
- **Priser** per vare (pakkepris, som vi selv taster ind) og en ugetotal over for et **budget** med advarsel. Budgettet tæller det, vi **køber** (hele pakker).
- **Pris per portion** på hver opskrift.
- **"Sidst lavet"** og forslag til retter, vi ikke har haft i lang tid.
- **Kogetilstand**: én opskrift med store, tydelige trin, så indkøberen også kan lave maden.

### Version 3: bonus
- RRhub-forside med flere moduler.
- Import af opskrifter fra en URL.
- AI-forslag, fx "hvad kan vi lave med det, vi har?".

## Rammer og beslutninger

- Én udvikler bygger den alene, og den må ikke tage alt for lang tid. Hold version 1 lille.
- Teknologier, vi kender: Java/Spring Boot, PostgreSQL, HTML/CSS/JS uden framework, Docker og Clerk til login.
- Den skal køre på nettet og være **sikker i den virkelige verden**: HTTPS, login, backup af databasen og ingen hemmeligheder i koden.
- Indkøbslisten opdaterer sig med få sekunders mellemrum (polling). Rigtig realtid er ikke nødvendig.
- Der findes ikke en åben database med Netto-priser, så vi taster priserne ind selv, og appen husker dem.

## Besluttet 4. november 2026

- **Hosting:** en lille VPS (fx Hetzner) med Docker Compose, Caddy til HTTPS og en natlig, krypteret backup af databasen, som sendes væk fra serveren.
- **Repo:** offentligt (portfolio). Rigtige navne, opskrifter og persondata holdes ude af kode, seed-data og commits.
- **Måltider:** kun aftensmad i version 1. Datamodellen kan udvides med frokost senere.
- **Rester:** en dag kan markeres som "rester fra <dag>" i samme uge. Den dag giver ingen indkøb, og kildedagens ret laves til flere personer.

Datamodel og byggeplan står i `docs/plan-v1.md`, og mockups af skærmene ligger i `design/`.
