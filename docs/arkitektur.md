# Arkitektur

Overblik over, hvordan RRhub er bygget, og hvor den kører. Se [[klassediagram]] for klasserne og [[sekvensdiagrammer]] for, hvad der sker ved et kald.

## Systemet i ét billede

```mermaid
flowchart LR
    subgraph Telefon["Telefon eller computer"]
        PWA["Browser / PWA<br/>HTML, CSS, JS uden framework"]
    end
    Clerk["Clerk<br/>login og JWT"]
    subgraph Server["VPS (fra trin 11)"]
        Caddy["Caddy<br/>HTTPS"]
        subgraph Docker["Docker Compose"]
            App["Spring Boot-app<br/>Java 21, port 8082"]
            DB[("PostgreSQL 16")]
        end
        Backup["Natlig pg_dump<br/>krypteret"]
    end
    Lager["Backup-lager<br/>uden for serveren"]

    PWA -- "log ind" --> Clerk
    PWA -- "HTTPS + Bearer-token" --> Caddy --> App
    App -- "henter nøgler (JWKS)" --> Clerk
    App -- "JPA" --> DB
    DB --> Backup --> Lager
```

Lokalt kører det samme uden Caddy: `docker compose up -d` starter app og database, og appen åbnes på http://localhost:8082.

## Lag i appen

```mermaid
flowchart TB
    Static["static/<br/>HTML, CSS, JS"] -->|fetch med token| Controller
    Controller["Controller<br/>@RestController, validering, DTO'er som records"]
    Service["Service<br/>forretningsregler, transaktioner"]
    Repo["Repository<br/>Spring Data JPA"]
    Entity["Entity<br/>JPA-klasser, der svarer til tabellerne"]
    DB[("PostgreSQL<br/>schema.sql, ddl-auto=validate")]
    Security["Security<br/>Clerk-JWT, ROLE_MEMBER"]
    Current["CurrentHousehold"]

    Security -.->|før hvert kald| Controller
    Controller --> Service --> Repo --> DB
    Repo --- Entity
    Service --> Current
```

| Lag | Ansvar | Eksempel |
|---|---|---|
| Frontend | Viser data, kalder API'et med Clerk-token, aldrig `innerHTML` med data | `varer.html`, `js/varer.js`, `opskrifter.html` + `js/opskrifter.js` (liste, søgning, favoritter), `opskrift.html` + `js/opskrift.js` (visning med skalerede mængder og ▶ Start), `js/cook-mode.js` (kogetilstanden som visning i `opskrift.html`: ét trin ad gangen, adressen `#koge-trin-3` med `history.pushState`, så tilbage-knap og genindlæsning virker, swipe og piletaster, portionsark og Screen Wake Lock), `opskrift-formular.html` + `js/opskrift-formular.js` (ny og ret opskrift: tre tekstfelter, forhåndsvisning, vælg eller opret vare, ret koblinger til trin), `js/recipe-ui.js` (fælles login, API-kald, fejlsvar, enheder, favorit-hjerte, farveflade og de DOM-stykker, opskriften og kogetilstanden deler: trintekst og ingrediensrækker), `js/recipe-image.js` (billedet: gør det klar på canvas, gem og slet, hent med login som blob-URL, lazy-load i listen med højst 3 samtidige kald), `ugeplan.html` + `js/ugeplan.js` (Tavlen: ugen som syv felter, ugeskift med `?uge=` og `history.pushState`, arket for en dag som native `<dialog>` med Hjemme/Ude, personer, "Rester fra …" og ret-vælger; tavlen tegnes altid ud fra ugen i svaret, og ugen hentes igen, når arket åbnes, og når appen får fokus), `indkoebsliste.html` + `js/indkoebsliste.js` (indkøbslisten: afdelinger, rund knap med "I butikken / Derhjemme" gemt i `localStorage`, Klaret med "Flyt tilbage", manuelle linjer, "Opdater liste"; tryk vises med det samme og sendes som `PATCH`; polling hvert 4. sekund med `?sinceRevision` (204 = uændret), kun én hentning ad gangen og pause, når fanen er skjult; alle kald har en tidsgrænse på 10 s; "Ingen forbindelse" slår knapperne fra, til en hentning lykkes igen; en trykket linje bliver stående 450 ms, så et dobbelttryk ikke rammer næste vare) |
| Ren frontend-logik | ES-moduler uden DOM, der kan testes med Node | `js/amount.js` (skalering og visning af mængder), `js/recipe-text.js` (titelreglen "\| 4 personer", tekstfelterne genskabt fra en gemt opskrift, forhåndsvisningens grupper, trinkoblinger rettet i hånden, forespørgslen til gem og serverens feltstier), de rene hjælpere i `js/recipe-image.js` (størrelse højst 1200 px, kvalitet under 900 KB, billedets adresse med `?v=`, Retry-After og begrænsning på samtidige kald), `js/recipe-steps.js` (trinteksten med fede, skalerede mængder og ingredienserne pr. trin til både opskriften og kogetilstanden, den flade trinliste med del-opskrifternes trin sat ind og deres faktor `gange × personer / rettens portioner` (`withComponents`, trin 6i), kogetilstandens navigation, knappernes tekst, adressen ↔ trin, swipe-grænsen og skærmlæserens tekst), `js/week-plan.js` (ugeregning i UTC på hele datoer: mandagen, ISO-ugenummer, ugens datoer og ugeskift hen over nytår og sommertid; gyldige kilder til rester; feltets tekst som "rester tirsdag"; og hvilke felter der er ændret, så `PUT` kun sender dem), `js/shopping-list.js` (listen delt i åbne afdelinger og Klaret, Købt/Har vi ud fra vælgeren, mængde- og pakketekster, og `createTapTracker`: et tryk gælder, til en hentning, der startede efter `PATCH`-svaret, har bekræftet det, og kun det seneste tryk pr. linje sendes; `withTimeout` med egen AbortController i stedet for `AbortSignal.timeout/any`, så ældre Safari også er med) |
| Controller (`controller`) | URL'er, validering af input, laver entiteter om til svar | `ItemController` |
| DTO (`dto`) | Records til forespørgsler og svar, med valideringsannotationer og `of(...)`. Tekst renses for kontroltegn (fx NUL) i forespørgslerne med `Texts`, før den valideres | `ItemRequest`, `ItemDetail`, `Texts` |
| Service (`service`) | Regler som "et ord peger på én vare" og reglerne for rester, husstandsfilter og låse ved samtidige ændringer | `ItemService`, `WeekPlanService`, `ShoppingListService` |
| Repository (`repository`) | Forespørgsler, altid med `householdId` | `ItemRepository` |
| Entity (`model`) | Tabellerne som Java-objekter | `Item`, `ItemAlias` |
| Ren logik (`parse`, `model`, `service`) | Kode uden database, der er nem at teste | `IngredientParser`, `Unit`, `ShoppingListCalculator`, `ShoppingListMerger` |

## Pakker

```
dk.rrhub
├── RrhubApplication
├── core                 fælles for alle moduler: husstand, medlemmer, afdelinger, /api/me
│   ├── controller       MeController, DepartmentController, HealthController, ClerkConfigController
│   ├── service          DepartmentService, CurrentHousehold, HouseholdMemberSync
│   ├── repository       AppUserRepository, HouseholdRepository, DepartmentRepository
│   ├── model            Household, AppUser, Department
│   ├── dto              MeResponse, DepartmentResponse, OrderRequest
│   ├── json             StrictEnumModule (enums kun som deres præcise navn)
│   ├── security         ClerkConfig, SecurityConfig, HouseholdMembers, HouseholdMemberConverter
│   └── exception        ApiExceptionHandler, ApiError, NotFoundException, ConflictException, InvalidInputException,
│                        TooLargeException, UnsupportedFormatException, ServiceBusyException
└── madplan              varer, alternative navne, enheder, opskrifter og deres billeder, ugeplanen, indkøbslisten
    ├── controller       ItemController, RecipeController, RecipeImageController, WeekPlanController,
    │                    ShoppingListController
    ├── service          ItemService, RecipeService, RecipeImageService, RecipeImageStore, JpegSanitizer,
    │                    WeekPlanService, ShoppingListCalculator, ShoppingListMerger, ShoppingListService
    ├── repository       ItemRepository, ItemAliasRepository, RecipeRepository, RecipeImageRepository,
    │                    WeekPlanRepository, PlanMealRepository, ShoppingListRepository, ShoppingListLineRepository
    ├── model            Item, ItemAlias, Unit, Recipe, RecipeStep, RecipeIngredient, RecipeImage,
    │                    WeekPlan, PlanMeal, MealType, CalculatedLine, ShoppingList, ShoppingListLine,
    │                    LineSource, LineStatus
    ├── dto              ItemRequest, ItemData, ItemSummary, ItemDetail, AliasRequest, AliasResponse,
    │                    RecipeRequest, RecipeSummary, RecipeDetail, RecipeComponentResponse, ImageVersionResponse,
    │                    PlanDayRequest, WeekResponse, PlanDayResponse, PlanRecipeResponse, WeekPath,
    │                    ShoppingListResponse, ShoppingListLineResponse, ShoppingListLineRequest, LineStatusRequest m.fl.
    └── parse            opskriftsparseren (ren Java): IngredientParser, StepParser, StepLinker,
                         RecipeTextSplitter, IngredientMentions, FahrenheitConverter, ItemMatcher, CatalogItemMatcher,
                         IngredientParseService, RecipeParseService og deres records
```

Hvert modul er delt i de samme MVC-pakker, så et nyt modul får samme form. `parse` er en selvstændig komponent uden database og er derfor ikke delt op i lag.

`core` er fælles for alle fremtidige moduler i RRhub. `madplan` er det første modul.

## Sikkerhed

- **Login:** Clerk står for login. Serveren tjekker tokenets signatur (JWKS), udsteder, udløb og hvilken side det kommer fra (azp).
- **Adgang:** kun Clerk-brugere på listen `HOUSEHOLD_MEMBERS` i `.env` får rollen MEMBER. Alle `/api/**` undtagen `/api/health` og `/api/clerk-config` kræver den. Uden token svarer serveren 401, og med token uden medlemskab 403.
- **Husstand:** alle opslag filtreres på husstanden, så et fremmed id giver 404. En ret fra en anden husstand i en ugeplan giver 400 (`recipeId`). En uge (`/api/weeks/{weekStart}`) og dens indkøbsliste slås altid op i den indloggedes husstand, så en anden husstands uge kan ikke nås. En linje (`/api/shopping-list-lines/{id}`) findes via listen, ugen og husstanden, så en fremmed linje giver 404.
- **Clerk-appen** står på Invite-only, så ingen selv kan oprette en konto.
- **Hemmeligheder** findes kun i `.env`, som ikke er i git. Repoet er offentligt, så der står ingen rigtige navne eller id'er i koden.
- **Billed-upload** (trin 6d): serveren ser kun på indholdet, aldrig filnavn eller Content-Type. Højst 1 MB (413, Spring stopper større uploads), JPEG-signatur, en lineær gennemgang af markørerne (højst 32 scans, ét billede og 4 farvekanaler, så en "CPU-bombe" afvises) og ImageIO-afkodning (ellers 415), og størrelsen læses fra headeren, før billedet afkodes (over 1600 px giver 400, så en dekompressionsbombe aldrig pakkes ud). Højst 2 billeder omkodes på én gang, ellers 503 efter 5 sekunder, og omkodningen holder ingen databaseforbindelse. Billedet gemmes som en ny JPEG, så EXIF, GPS og skjulte data forsvinder. Svaret er altid `image/jpeg` med `nosniff`, og det kræver login som resten af API'et. Browseren (trin 6e) skalerer billedet til højst 1200 px og 900 KB, før det sendes, så en almindelig upload aldrig rammer grænserne; serveren tjekker alligevel det hele igen. Billedet hentes med `fetch` og token og vises som et blob-URL, så det aldrig ligger på en offentlig adresse, og service workeren (trin 12) cacher aldrig noget fra `/api/`.
- **Samtidige ændringer:** ugeplanen låser ugen, og indkøbslisten låser listens række (`SELECT ... FOR UPDATE`), før linjerne ændres. Låserækkefølgen er altid ret (FOR SHARE), uge, dage, liste, linjer, så to samtidige kald venter på hinanden i stedet for at give deadlock eller miste en ændring. Når en opskrift får del-opskrifter (trin 6h), låses retten (FOR UPDATE) og derefter del-opskrifterne (FOR SHARE, sorteret efter id), før reglerne for ét niveau tjekkes, så to samtidige PUT ikke tilsammen kan give to niveauer, og en del-opskrift ikke kan slettes, mens den tages i brug.
- **Service worker** (trin 12): cacher kun app-skallen fra en fast liste (sider, CSS, JS, fonte, ikoner, manifest), aldrig `/api/*`, andre domæner eller requests med Authorization.
- **Planlagt:** Content-Security-Policy (se `deploy/Caddyfile.rrhub`).

## Teknologier

| Del | Valg |
|---|---|
| Backend | Java 21, Spring Boot 3.5 (Web, Data JPA, Validation, Security, OAuth2 Resource Server) |
| Database | PostgreSQL 16, `schema.sql` til en ny database og idempotente migrationer i `database/migrations/` til en database i brug (fra 13. nov.), Hibernate validerer skemaet ved opstart |
| Frontend | HTML, CSS og JavaScript uden framework eller byggetrin (ES-moduler med `<script type="module">`), installerbar som PWA (trin 12) |
| Login | Clerk |
| Drift | Docker Compose, senere en VPS med Caddy og krypteret backup |
| JSON | Jackson. Decimaltal i heltalsfelter afvises (`spring.jackson.deserialization.accept-float-as-int=false`). Enums skal stå præcis som navnet: tal afvises (`fail-on-numbers-for-enums=true`), og mellemrum omkring navnet afvises af `core.json.StrictEnumModule` |
| Tests | JUnit 5, Mockito, `@WebMvcTest`. Køres i Docker med Maven-imaget. `ShoppingListDatabaseTest` og `RecipeComponentDatabaseTest` (`@SpringBootTest` mod en rigtig PostgreSQL) kører kun, når `RRHUB_TEST_DATABASE_URL` peger på en midlertidig database (se README). JavaScript-logik (`amount.js`, `recipe-text.js`, `recipe-image.js`, `recipe-steps.js`, `week-plan.js`, `shopping-list.js`) testes med Nodes indbyggede `node --test` i `src/test/js/`, uden afhængigheder, i Docker med `node:22-alpine` |
