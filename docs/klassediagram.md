# Klassediagram

Java-klasserne, som de ser ud efter trin 9. Getters, konstruktører og private hjælpemetoder er udeladt. Diagrammet er delt i ni afsnit, så det kan læses. Se [[arkitektur]] for, hvordan lagene hænger sammen, og [[domaenemodel]] for begreberne.

Pakker: `dk.rrhub.core` (husstand, login, fælles web-ting) og `dk.rrhub.madplan` (modulet). Hvert modul er delt i MVC-pakker: `controller`, `service`, `repository`, `model` (entiteter og `Unit`) og `dto` (records til forespørgsler og svar, fx `ItemRequest`, `ItemDetail`, `DepartmentResponse`, `MeResponse`). Dertil `core.security` (Clerk, medlemsliste, SecurityConfig), `core.exception` (fejlsvar) og `madplan.parse` (opskriftsparseren). Diagrammerne viser klassenavne uden pakke; se pakketræet i [[arkitektur]].

Frontenden (trin 6a-7b: `opskrifter.js`, `opskrift.js`, `cook-mode.js`, `opskrift-formular.js`, `recipe-ui.js`, `recipe-text.js`, `recipe-image.js`, `recipe-steps.js`, `amount.js`, `ugeplan.js` og `week-plan.js`) er JavaScript-moduler uden klasser og er ikke med i diagrammet. Trin 6e, 6f og 7b ændrede ingen Java-klasser (6f og 7b er kun frontend: data kommer fra `GET /api/recipes/{id}` og `/api/weeks/{weekStart}`; 7b tilføjer kun `/ugeplan.html` til de sider, `SecurityConfig` lader hente uden login). Se frontend-rækkerne i [[arkitektur]].

Request-DTO'erne (`RecipeRequest`, `StepRequest`, `RecipeIngredientRequest`, `RecipeParseRequest`, `RecipeSplitRequest`, `ItemRequest`, `AliasRequest` og `ShoppingListLineRequest`) renser deres tekster i den kompakte konstruktør med den pakke-private hjælpeklasse `Texts` (`singleLine`, `multiLine`, `singleLineOrNull`, `multiLineOrNull`): kontroltegn som NUL og usynlige tegn som U+200B, U+FEFF og retningstegn fjernes (ZWJ og variantvælgere til emoji bliver), og tekst på én linje får mellemrum i stedet for linjeskift. Enums i JSON skal stå præcis som navnet: `fail-on-numbers-for-enums` afviser tal, og `core.json.StrictEnumModule` afviser mellemrum omkring navnet ("HAVE "), begge med 400 ved feltet. `Texts.shorten` afkorter tekst, serveren selv har lavet (indkøbslistens kolonner), med "…" uden at dele en emoji. Den er ikke med i diagrammerne.

## 1. Entiteter (model)

```mermaid
classDiagram
    direction LR

    class Household {
        <<Entity>>
        -Integer id
        -String name
        -short defaultPersons
    }
    class AppUser {
        <<Entity>>
        -Integer id
        -String clerkUserId
        -String initials
        -OffsetDateTime createdAt
        +changeInitials(String)
    }
    class Department {
        <<Entity>>
        -Integer id
        -String name
        -short sortOrder
        +changeSortOrder(short)
    }
    class Item {
        <<Entity>>
        -Integer id
        -String name
        -Unit unit
        -BigDecimal packageSize
        -String packageLabel
        -boolean staple
        +update(name, department, unit, packageSize, packageLabel, staple)
        +addAlias(String) ItemAlias
        +removeAlias(ItemAlias)
    }
    class ItemAlias {
        <<Entity>>
        -Integer id
        -String alias
    }
    class Unit {
        <<enumeration>>
        G
        KG
        ML
        DL
        L
        SPSK
        TSK
        STK
        PK
        +dimension() Dimension
        +factor() BigDecimal
        +canConvert(Unit) boolean
        +convert(BigDecimal, Unit) BigDecimal
    }
    class Dimension {
        <<enumeration>>
        MASS
        VOLUME
        COUNT
        PACKAGE
    }

    AppUser "*" --> "1" Household
    Department "*" --> "1" Household
    Item "*" --> "1" Household
    Item "*" --> "1" Department
    Item "1" *-- "*" ItemAlias : aliases
    ItemAlias "*" --> "1" Household
    Item --> Unit
    Unit --> Dimension
```

## 2. Varekatalog: controller → service → repository

```mermaid
classDiagram
    direction LR

    class ItemController {
        <<RestController /api/items>>
        +list(q) List~ItemSummary~
        +get(id) ItemDetail
        +create(ItemRequest) ItemDetail
        +update(id, ItemRequest) ItemDetail
        +delete(id)
        +addAlias(id, AliasRequest) AliasResponse
        +deleteAlias(id, aliasId)
    }
    class ItemService {
        <<Service>>
        +search(query) List~Item~
        +get(id) Item
        +create(ItemData) Item
        +update(id, ItemData) Item
        +delete(id)
        +addAlias(itemId, alias) ItemAlias
        +deleteAlias(itemId, aliasId)
    }
    class ItemRepository {
        <<JpaRepository>>
        +findByIdAndHouseholdId(id, householdId)
        +search(householdId, pattern)
        +existsByName(householdId, name)
        +findByName(householdId, name)
        +findAllWithAliases(householdId)
    }
    class ItemAliasRepository {
        <<JpaRepository>>
        +existsByAlias(householdId, alias)
        +findByAlias(householdId, alias)
    }
    class DepartmentController {
        <<RestController /api/departments>>
        +list() List~DepartmentResponse~
        +reorder(OrderRequest)
    }
    class DepartmentService {
        <<Service>>
        +list() List~Department~
        +reorder(List~Integer~ ids)
    }
    class DepartmentRepository {
        <<JpaRepository>>
        +findByIdAndHouseholdId(id, householdId)
    }
    class CurrentHousehold {
        <<Component>>
        +currentUser() AppUser
        +householdId() Integer
    }

    ItemController --> ItemService
    ItemService --> ItemRepository
    ItemService --> ItemAliasRepository
    ItemService --> DepartmentRepository
    ItemService --> CurrentHousehold
    DepartmentController --> DepartmentService
    DepartmentService --> DepartmentRepository
    DepartmentService --> CurrentHousehold
```

Alle services spørger `CurrentHousehold`, hvilken husstand den indloggede hører til, og slår kun op inden for den. Et id fra en anden husstand giver derfor 404.

## 3. Login og husstand (security)

```mermaid
classDiagram
    direction LR

    class SecurityConfig {
        <<Configuration>>
        +securityFilterChain(http) SecurityFilterChain
    }
    class ClerkConfig {
        <<Configuration>>
        +publishableKey() String
        +jwtDecoder() JwtDecoder
        +frontendApi(publishableKey)$ String
        +validator(issuer, authorizedParties)$
    }
    class HouseholdMembers {
        <<Component>>
        +all() List~Member~
        +isMember(clerkUserId) boolean
    }
    class Member {
        <<record>>
        clerkUserId
        initials
    }
    class HouseholdMemberConverter {
        <<Converter Jwt→Authentication>>
        +convert(Jwt) AbstractAuthenticationToken
    }
    class HouseholdMemberSync {
        <<ApplicationRunner>>
        +run(args)
    }
    class CurrentHousehold {
        <<Component>>
        +currentUser() AppUser
        +householdId() Integer
    }
    class MeController {
        <<RestController /api/me>>
        +me() MeResponse
    }
    class ClerkConfigController {
        <<RestController /api/clerk-config>>
    }

    SecurityConfig --> ClerkConfig : JwtDecoder
    SecurityConfig --> HouseholdMemberConverter
    HouseholdMemberConverter --> HouseholdMembers : ROLE_MEMBER?
    HouseholdMembers *-- Member
    HouseholdMemberSync --> HouseholdMembers : læser .env
    HouseholdMemberSync --> AppUserRepository : upsert
    CurrentHousehold --> HouseholdMembers
    CurrentHousehold --> AppUserRepository
    MeController --> CurrentHousehold
    ClerkConfigController --> ClerkConfig
```

## 4. Opskriftsparser (ingredienser, trin og kobling)

```mermaid
classDiagram
    direction LR

    class IngredientParseService {
        <<Service>>
        +parse(ingredientsText) List~ParsedIngredient~
        +parseWithCatalog(ingredientsText) WithCatalog
    }
    class WithCatalog {
        <<record>>
        ingredients
        namesByItemId
    }
    class IngredientParser {
        <<ren Java>>
        +IngredientParser(ItemMatcher)
        +parse(ingredientsText) List~ParsedIngredient~
        +checkSize(text)$
    }
    class ItemMatcher {
        <<interface>>
        +longestPrefixMatch(words) Optional~ItemMatch~
    }
    class CatalogItemMatcher {
        +CatalogItemMatcher(List~Entry~)
        +namesByItemId() Map
    }
    class ItemMatch {
        <<record>>
        itemId
        itemName
        staple
        wordCount
    }
    class ParsedIngredient {
        <<record>>
        rawText
        splitFrom
        group
        amountMin
        amount
        unit
        unitLabel
        name
        note
        convertedFrom
        itemId
        itemName
        isStaple
    }

    IngredientParseService --> ItemRepository : findAllWithAliases
    IngredientParseService --> CurrentHousehold
    IngredientParseService ..> CatalogItemMatcher : opretter
    IngredientParseService ..> IngredientParser : opretter
    IngredientParser --> ItemMatcher
    CatalogItemMatcher ..|> ItemMatcher
    ItemMatcher ..> ItemMatch
    IngredientParser ..> ParsedIngredient : giver
    ParsedIngredient --> Unit

    class RecipeParseService {
        <<Service>>
        +parse(ingredientsText, stepsText) RecipeParseResult
        +split(text) RecipeTextParts
    }
    class RecipeTextSplitter {
        <<ren Java>>
        +split(text) RecipeTextParts
        +checkSize(text)$
    }
    class RecipeTextParts {
        <<record>>
        name
        servings
        ingredientsText
        stepsText
        notes
        skippedLines
    }
    class StepParser {
        <<ren Java>>
        +parse(stepsText) ParsedSteps
        +checkSize(text)$
    }
    class FahrenheitConverter {
        <<ren Java>>
        toCelsius(text)$ String
    }
    class StepLinker {
        <<ren Java>>
        +link(ingredients, steps, namesByItemId)$ List~List~Integer~~
    }
    class IngredientMentions {
        <<ren Java>>
        +find(stepText, targets, knownNames)$ List~Mention~
    }
    class Target {
        <<record>>
        ingredientKey
        name
        itemName
        otherNames
    }
    class Mention {
        <<record>>
        ingredientKey
        start
        end
    }
    class ParsedSteps {
        <<record>>
        steps
        notes
    }
    class RecipeParseResult {
        <<record>>
        ingredients
        steps
        notes
        unknownCount
    }
    class LinkedIngredient {
        <<record>>
        felterne fra ParsedIngredient
        stepIndexes
    }
    class ParsedStep {
        <<record>>
        text
    }

    RecipeParseService --> IngredientParseService : parseWithCatalog
    IngredientParseService ..> WithCatalog : giver
    RecipeParseService ..> StepParser : bruger
    RecipeParseService ..> StepLinker : bruger
    RecipeParseService ..> RecipeParseResult : giver
    RecipeParseService ..> RecipeTextSplitter : bruger
    RecipeTextSplitter ..> RecipeTextParts : giver
    RecipeTextSplitter ..> StepParser : samme nummer- og tipregler
    StepParser ..> FahrenheitConverter
    StepParser ..> ParsedSteps : giver
    StepLinker ..> IngredientMentions : samme ordregel
    StepLinker ..> ParsedIngredient : læser
    IngredientMentions ..> Target
    IngredientMentions ..> Mention : giver
    RecipeParseResult *-- LinkedIngredient
    RecipeParseResult *-- ParsedStep
```

Parseren er ren Java uden Spring og uden database. Den kan derfor testes med et katalog i hukommelsen, og det er grunden til, at den har over 300 tests. Servicen henter husstandens varer og alternative navne én gang og giver dem til parseren.

`RecipeParseService` samler forhåndsvisningen til `POST /api/recipes/parse`: ingredienserne fra `IngredientParseService`, trin og tips fra `StepParser` (regel 8-10, °F via `FahrenheitConverter`) og koblingen fra `StepLinker` (regel 11). Hver ingrediens får `stepIndexes`: alle de trin, der nævner den (tom, når intet trin gør). `IngredientMentions` er ordreglen, som `StepLinker` bruger til at se, om et trin nævner en ingrediens. Den finder også de fede ord i trinteksten (`steps[].mentions`) ved `GET /api/recipes/{id}`, så kobling og visning altid er enige. `ingredientKey` er index i ingredienslisten; ved GET bliver det til ingrediensens id i svaret. `RecipeTextSplitter` (trin 6g, regel 12-17) deler en hel indsat tekst i navn, portioner og formularens tre felter til `POST /api/recipes/split`. Den rører hverken kataloget eller databasen og giver tekst, ikke tolkede ingredienser: frontenden udfylder felterne og kalder `parse` bagefter, så opdelingen kan rettes i felterne. Den genbruger `StepParser`s regler for nummerering, Live Text og "Tip:", så de to er enige om, hvad et trin er. Katalogets navne og aliasser pr. vare (`namesByItemId`) kommer fra det katalog, der allerede er hentet til ingrediensparseren, så der er intet ekstra databaseopslag. De bruges som ekstra navne ("fløden" for Piskefløde) og som kendte ord, så "peber" ikke matcher "peberfrugten". GET giver `IngredientMentions.find` de samme aliasser (`Target.otherNames`) og kendte navne, så de fede ord passer med koblingen (se afsnit 5).

## 5. Opskrifter

```mermaid
classDiagram
    direction LR

    class Recipe {
        <<Entity>>
        -Integer id
        -String name
        -short servings
        -String sourceUrl
        -String notes
        -boolean favorite
        -OffsetDateTime imageUpdatedAt
        -OffsetDateTime createdAt
        -OffsetDateTime updatedAt
        +update(name, servings, sourceUrl, notes)
        +setFavorite(boolean)
        +clearContent()
        +addStep(text) RecipeStep
        +addIngredient(Data, Item, RecipeStep) RecipeIngredient
        +addIngredient(Data, Item, Collection~RecipeStep~, Recipe) RecipeIngredient
        +unknownCount() int
        +imageReplaced(now) OffsetDateTime
        +imageRemoved()
        +hasImage() boolean
    }
    class RecipeStep {
        <<Entity>>
        -Integer id
        -short position
        -String text
    }
    class RecipeIngredient {
        <<Entity>>
        -Integer id
        -short position
        -String groupName
        -String rawText
        -String name
        -BigDecimal amountMin
        -BigDecimal amount
        -Unit unit
        -String unitLabel
        -String note
        -boolean choosable
        +getComponentRecipeId() Integer
        +isComponent() boolean
        +isChoosable() boolean
    }

    Recipe "*" --> "1" Household
    Recipe "1" *-- "*" RecipeStep : steps
    Recipe "1" *-- "*" RecipeIngredient : ingredients
    RecipeIngredient "*" --> "0..1" Item : item
    RecipeIngredient "*" --> "*" RecipeStep : steps (step_ingredient)
    RecipeIngredient "*" --> "0..1" Recipe : componentRecipe
    RecipeIngredient --> Unit

    class RecipeController {
        <<RestController /api/recipes>>
        +parse(RecipeParseRequest) RecipeParseResponse
        +split(RecipeSplitRequest) RecipeSplitResponse
        +list(q, favorite) List~RecipeSummary~
        +get(id) RecipeDetail
        +create(RecipeRequest) RecipeDetail
        +update(id, RecipeRequest) RecipeDetail
        +favorite(id, FavoriteRequest) RecipeSummary
        +delete(id)
    }
    class RecipeService {
        <<Service>>
        +parse(ingredientsText, stepsText) RecipeParseResult
        +split(text) RecipeTextParts
        +search(query, favorite) List~RecipeSummary~
        +get(id) RecipeDetail
        +create(RecipeRequest) RecipeDetail
        +update(id, RecipeRequest) RecipeDetail
        +setFavorite(id, favorite) RecipeSummary
        +delete(id)
    }
    class RecipeRepository {
        <<JpaRepository>>
        +findByIdAndHouseholdId(id, householdId)
        +findForUpdate(id, householdId)
        +findForShare(id, householdId)
        +findWithIngredients(id, householdId)
        +search(householdId, pattern, favorite)
        +countUnknownByRecipe(householdId)
        +findAllForShare(ids, householdId)
        +findIdsWithComponents(ids)
        +findParentNames(componentRecipeId)
        +findAllWithIngredients(ids, householdId)
        +findAllWithSteps(ids, householdId)
        +findIdsAndNames(householdId)
    }
    class RecipeRequestValidator {
        <<ConstraintValidator>>
        +isValid(RecipeRequest, context) boolean
    }

    RecipeController --> RecipeService
    RecipeController ..> RecipeRequestValidator : valideres
    RecipeService --> RecipeRepository
    RecipeService --> ItemRepository : findAllByIdInAndHouseholdId
    RecipeService --> CurrentHousehold
    RecipeService --> RecipeParseService : parse
    RecipeService --> IngredientParseService : catalogNames
    RecipeService ..> IngredientMentions : mentions ved GET
    RecipeService --> PlanMealRepository : lockWeeksUsingRecipe og clearLeftoversWithoutRecipe ved slet
```

`Recipe` ejer sine trin og ingredienser (`cascade` og `orphanRemoval`), og begge lister er sorteret efter `position`, der starter ved 0. En ingrediens peger på et vilkårligt antal trin (`@ManyToMany` over tabellen `step_ingredient`, hentet i portioner med `@BatchSize`) og på en vare, eller på ingen vare, når den er ukendt. `PUT` tømmer begge lister, flusher (så de gamle trin er slettet, før de nye rammer `UNIQUE (recipe_id, position)`), lægger de nye trin på og flusher igen, før ingredienserne lægges på. Så indsættes trinkoblingerne med det samme. Det hele sker i én transaktion, og `stepIndexes` i forespørgslen bliver til de tilsvarende `RecipeStep` (samme index to gange giver én kobling). Ret, favorit og slet henter opskriften med `findForUpdate` (`SELECT ... FOR UPDATE`), så to samtidige ændringer af samme opskrift venter på hinanden, og den sidste vinder.

Rettede koblinger til trin (trin 6c) kræver ingen ændring her: formularen sender sine `stepIndexes` pr. ingrediens. Den husker selv rettelserne på tværs af tolkninger og ved redigering ud fra ingrediensens gruppe + `rawText` og trinnets tekst (`applyStepOverrides` og `overridesFromSaved` i `recipe-text.js`).

Valideringen sker i to lag. Bean Validation på `RecipeRequest` tjekker længder og grænser, og `RecipeRequestValidator` tjekker reglerne på tværs af felter (interval, enhed og ord, `stepIndexes`) med felt-stier som `ingredients[3].stepIndexes`. Servicen tjekker, at hver `itemId` hører til husstanden, i ét opslag.

**"Vælg selv"-grupper (trin 7d).** `RecipeIngredient.choosable` markerer en gruppe, hvor man vælger for hver dag ("Fyld (vælg):"). `IngredientParser` fjerner "(vælg)" fra gruppens navn og sætter `choosable` på alle gruppens linjer (`ParsedIngredient`, `LinkedIngredient`). `RecipeIngredientRequest.choosable` er et `Boolean`, der skal stå der: mangler det, afviser `RecipeRequestValidator` hele opskriften som en forældet side, ellers kun med gruppe og ens i hele gruppen. Fra trin 7e tæller `ShoppingListCalculator` kun dagens valg (se "Tilpas til i dag").

**Del-opskrifter (trin 6h).** En ingrediens med `componentRecipe` er en anden af husstandens opskrifter ("1 portion guacamole"): `amount` er antal gange, `unitLabel` er "portion", og der er ingen vare, enhed eller interval. `RecipeRequestValidator` tjekker de regler og, at samme del-opskrift kun står én gang. `RecipeService` låser del-opskrifterne med `findAllForShare` (`FOR SHARE`, sorteret efter id) efter rettens egen `findForUpdate`, og tjekker derefter, at de findes i husstanden, ikke er retten selv, ikke selv har del-opskrifter (`findIdsWithComponents`), og at retten ikke selv bruges som del-opskrift (`findParentNames`). Alle fejl står ved `ingredients[i].componentRecipeId`. Kun ét niveau, og to samtidige PUT kan ikke tilsammen give to: den ene venter på den andens lås og ser bagefter dens resultat. `delete` giver 409 med rettenes navne, hvis opskriften bruges som del-opskrift (`RESTRICT` i databasen er sikkerhedsnettet). `GET` giver `components` (én pr. del-opskrift med ingredienser, trin med `mentions` og noter), bygget med samme hjælper som rettens egne ingredienser og trin. Del-opskrifterne hentes med to ekstra forespørgsler i alt (`findAllWithIngredients` og `findAllWithSteps`), fordi to lister ikke kan join-fetches sammen (`MultipleBagFetchException`). `IngredientParseService` slår opskrifternes navne op (`findIdsAndNames`, kun når en linje har "portion") og sætter `componentRecipeId` og `componentRecipeName` på `ParsedIngredient` og `LinkedIngredient`; en del-opskrift tæller ikke som ukendt.

Ved `GET` regner servicen de fede ord ud med `IngredientMentions.find` for de ingredienser, der er koblet til hvert trin. Varens navn og aliasser (`Target.otherNames`) og katalogets kendte navne kommer fra ét katalogopslag (`IngredientParseService.catalogNames`), så de fede ord følger samme regel som koblingen. Svarene (`RecipeDetail`, `RecipeSummary`) bygges i servicen, inden transaktionen slutter.

## 6. Billede til en ret (trin 6d)

```mermaid
classDiagram
    direction LR

    class RecipeImage {
        <<Entity>>
        -Integer recipeId
        -byte[] data
        -short width
        -short height
        -OffsetDateTime uploadedAt
    }
    class RecipeImageController {
        <<RestController /api/recipes/id/image>>
        +replace(id, MultipartFile) ImageVersionResponse
        +get(id) ResponseEntity~byte[]~
        +delete(id)
    }
    class RecipeImageService {
        <<Service>>
        +replace(recipeId, bytes) long
        +image(recipeId) StoredImage
        +delete(recipeId)
    }
    class RecipeImageStore {
        <<Component>>
        +save(recipeId, householdId, CleanJpeg, uploadedBy, now) OffsetDateTime
    }
    class StoredImage {
        <<record>>
        data
        version
    }
    class JpegSanitizer {
        <<Component>>
        +sanitize(bytes) CleanJpeg
        +checkStructure(bytes)$
    }
    class CleanJpeg {
        <<record>>
        data
        width
        height
    }
    class RecipeImageRepository {
        <<JpaRepository>>
        +findForHousehold(recipeId, householdId)
        +upsert(recipeId, data, width, height, uploadedAt, uploadedBy)
        +deleteImage(recipeId) int
    }
    class ImageVersionResponse {
        <<record>>
        imageVersion
    }

    RecipeImage "*" --> "0..1" AppUser : uploadedBy
    RecipeImageController --> RecipeImageService
    RecipeImageController ..> ImageVersionResponse
    RecipeImageService --> JpegSanitizer
    RecipeImageService --> RecipeImageStore : kort transaktion
    RecipeImageService ..> StoredImage
    RecipeImageStore --> RecipeRepository : findForUpdate
    RecipeImageStore --> RecipeImageRepository : upsert
    JpegSanitizer ..> CleanJpeg : giver
    RecipeImageService --> RecipeRepository : existsByIdAndHouseholdId, findForUpdate
    RecipeImageService --> RecipeImageRepository
    RecipeImageService --> CurrentHousehold
    RecipeImageRepository ..> RecipeImage
```

`RecipeImage` har `recipe_id` som primærnøgle, og `Recipe` har bevidst ingen kobling til den. Billedets bytes hentes derfor kun ved `GET /api/recipes/{id}/image` og aldrig, når opskrifter listes eller vises. `imageVersion` i `RecipeSummary` og `RecipeDetail` kommer fra `Recipe.imageUpdatedAt`.

`JpegSanitizer` stoler ikke på filnavn eller Content-Type: filen må højst fylde 1 MB (413) og skal starte med JPEG-signaturen (415). Derefter gennemgår `checkStructure` markørerne lineært uden at afkode: flere end 32 scans (SOS), mere end ét billede (SOF) eller flere end 4 farvekanaler giver 415. Det stopper "CPU-bomber", fx en progressiv JPEG med tusindvis af scans, som ellers koster ImageIO ca. 20 ms pr. scan. Bredde og højde læses fra headeren, før billedet afkodes, og en side over 1600 px giver 400; det stopper dekompressionsbomber. Kan ImageIO ikke afkode billedet, eller advarer den (fx en afkortet fil), giver det 415. Til sidst skrives pixlerne som en helt ny JPEG (kvalitet 0,85, ellers 0,7), så EXIF, GPS og data efter slutmarkøren forsvinder. Bliver den nye fil alligevel over 1 MB, giver det 413 med beskeden "for detaljeret". Alt sker i hukommelsen. Højst 2 billeder afkodes på én gang (en `Semaphore`); den næste venter op til 5 sekunder og får ellers 503 med `Retry-After: 5`.

`RecipeImageService.replace` er bevidst ikke en transaktion. Den tjekker først billigt, at opskriften findes i husstanden (`existsByIdAndHouseholdId`), så et fremmed id giver 404 uden at koste CPU. Så omkoder den uden at holde en databaseforbindelse, og til sidst gemmer `RecipeImageStore.save` i en kort transaktion: den låser opskriften med `findForUpdate` (404, hvis den er slettet imens) og gemmer med en upsert (`INSERT ... ON CONFLICT DO UPDATE`), så et gammelt billede ikke hentes, før det erstattes. `Recipe.imageReplaced` giver en version i hele millisekunder, der altid er større end den forrige, og `recipe_image.uploaded_at` får samme værdi. Derfor kan `GET` se versionen uden at hente opskriften: kun `?v=` lig den nuværende version giver `private, max-age=31536000, immutable`, ellers `private, no-cache`. Slet låser også opskriften og giver 404, hvis der ikke er et billede.

Efter en sletning starter versionen forfra fra uret. Den kan i teorien ramme en gammel version, hvis serverens ur går baglæns, men så viser browseren højst det gamle billede fra sin egen private cache. Det er accepteret, fordi en kolonne kun til at huske den sidste version ikke er det værd i v1.

## 7. Ugeplan (trin 7a)

```mermaid
classDiagram
    direction LR

    class WeekPlan {
        <<Entity>>
        -Integer id
        -LocalDate weekStart
    }
    class PlanMeal {
        <<Entity>>
        -Integer id
        -short dayOfWeek
        -MealType mealType
        -short persons
        +plan(persons, Recipe, PlanMeal leftoversFrom)
        +clearLeftovers()
        +isLeftovers() boolean
        +canBeLeftoversSource() boolean
        +isLeftoversFrom(PlanMeal) boolean
    }
    class MealType {
        <<enumeration>>
        DINNER
    }

    WeekPlan "*" --> "1" Household
    PlanMeal "*" --> "1" WeekPlan : weekPlan
    PlanMeal "*" --> "0..1" Recipe : recipe
    PlanMeal "*" --> "0..1" PlanMeal : leftoversFrom
    PlanMeal --> MealType

    class WeekPlanController {
        <<RestController /api/weeks/weekStart>>
        +get(weekStart) WeekResponse
        +getDay(weekStart, dayOfWeek) PlanDayDetail
        +setDay(weekStart, dayOfWeek, PlanDayRequest) WeekResponse
        +removeDay(weekStart, dayOfWeek) WeekResponse
    }
    class WeekPlanService {
        <<Service>>
        +get(weekStart) WeekResponse
        +getDay(weekStart, dayOfWeek) PlanDayDetail
        +setDay(weekStart, dayOfWeek, PlanDayRequest) WeekResponse
        +removeDay(weekStart, dayOfWeek) WeekResponse
    }
    class RecipeAdjustment {
        <<Entity>>
        -AdjustmentKind kind
        -short position
        -String groupKey
        -String nameKey
        -short occurrence
        -BigDecimal amountMin
        -BigDecimal amount
        -Unit unit
        -Short forPersons
        +choose(PlanMeal, Recipe, RecipeIngredient)$
        +remove(PlanMeal, Recipe, RecipeIngredient)$
        +change(PlanMeal, Recipe, RecipeIngredient, min, amount, forPersons)$
        +add(PlanMeal, Recipe, rawText, name, Amount, note, Item, forPersons)$
        +targets(RecipeIngredient, occurrence) boolean
        +occurrenceOf(Recipe, RecipeIngredient)$ int
    }
    class AdjustmentKind {
        <<enumeration>>
        CHOOSE
        REMOVE
        CHANGE
        ADD
    }
    class DayIngredientsCalculator {
        <<ren beregning>>
        +version(Recipe, adjustments)$ DayVersion
        +needsChoice(Recipe, adjustments)$ boolean
    }
    class DayVersion {
        <<record>>
        +List~DayIngredient~ lines
        +List~RecipeAdjustment~ adjustments
        +Set~RecipeAdjustment~ stale
        +boolean needsChoice
        +counted() List~DayIngredient~
        +adjusted() boolean
    }
    class DayIngredient {
        <<record>>
        +RecipeIngredient ingredient
        +RecipeAdjustment adjustment
        +BigDecimal amount
        +int basePersons
        +boolean choosable
        +boolean chosen
        +boolean removed
        +counts() boolean
        +scale(value, persons) BigDecimal
    }
    class RecipeAdjustmentRepository {
        <<JpaRepository>>
        +findForWeek(weekPlanId)
        +findForMeal(planMealId)
        +deleteForMeal(planMealId) int
    }

    RecipeAdjustment "*" --> "1" PlanMeal : planMeal
    RecipeAdjustment "*" --> "1" Recipe : recipe
    RecipeAdjustment "*" --> "0..1" Item : item (ADD)
    RecipeAdjustment --> AdjustmentKind
    DayIngredientsCalculator ..> DayVersion : giver
    DayVersion --> DayIngredient
    WeekPlanService ..> DayIngredientsCalculator : adjusted, needsChoice, getDay
    WeekPlanService --> RecipeAdjustmentRepository
    WeekPlanService --> IngredientParseService : tolker ADD
    class WeekPath {
        <<dto>>
        +weekStart(LocalDate)$ LocalDate
        +dayOfWeek(int)$ int
    }
    class WeekPlanRepository {
        <<JpaRepository>>
        +findByHouseholdIdAndWeekStart(householdId, weekStart)
        +insertIfMissing(householdId, weekStart)
        +findForUpdate(householdId, weekStart)
    }
    class PlanMealRepository {
        <<JpaRepository>>
        +findWithRecipes(weekPlanId)
        +findForUpdate(weekPlanId)
        +lockWeeksUsingRecipe(recipeId) List~Integer~
        +clearLeftoversWithoutRecipe(householdId) int
    }

    WeekPlanController --> WeekPlanService
    WeekPlanController ..> WeekPath : tjekker adressen
    WeekPlanService ..> WeekPath
    WeekPlanService --> WeekPlanRepository
    WeekPlanService --> PlanMealRepository
    WeekPlanService --> RecipeRepository : findForShare
    WeekPlanService --> CurrentHousehold : currentUser (husstand og standardantal)
```

En dag er hjemme, når der findes en `PlanMeal`. Den har enten en ret, rester fra en tidligere dag eller ingen af delene (hjemme, intet valgt). `PlanMeal.plan` afviser både ret og rester. Resten af reglerne for rester går på tværs af dage og tjekkes i `WeekPlanService`: kilden skal være en tidligere dag i samme uge, være hjemme, have en ret og ikke selv være rester. Mister en kildedag sin ret (tom, rester eller ude), bliver dens restedage tomme. Skifter den bare ret, følger restedagene med.

`WeekPath` tjekker ugen og dagen i adressen (mandag, år 2000-2099, dag 1-7). Controlleren kalder den, før servicen kaldes, og servicen kalder den igen.

`PlanDayRequest` er en klasse og ikke en record, fordi den skal kunne skelne et udeladt felt fra `null`: Jackson kalder kun setteren, når feltet står i JSON'en, og setteren husker, at det er sendt. `PUT` ændrer derfor kun de sendte felter. En ret fjerner rester og omvendt, `null` fjerner kun sit eget felt, og `"persons": null` giver 400. Så kan to, der retter hver sit felt på samme dag (fx personer og ret), ikke slette hinandens ændring.

Ugen oprettes dovent: `GET` på en uge uden rækker giver 7 dage ude og opretter ingenting. `PUT` kalder `insertIfMissing` (`INSERT ... ON CONFLICT DO NOTHING`), så to, der gemmer den første dag samtidig, ikke rammer `UNIQUE`.

Låse: `PUT` med en ret låser først retten med `findForShare` (`FOR SHARE`), derefter ugen og dens dage med `findForUpdate` (`FOR UPDATE`, sorteret efter dag). `RecipeService.delete` låser retten (`FOR UPDATE`) og derefter alle dage i de uger, hvor retten er planlagt (`lockWeeksUsingRecipe`, sorteret efter uge og dag), før den sletter. Begge veje låser altså ret og derefter dage i samme rækkefølge, så de ikke kan give deadlock. Sletter nogen retten samtidig, venter den ene: enten gemmes dagen først og bliver tom ved sletningen, eller også finder `findForShare` ingen ret, og `PUT` giver 400 "Retten findes ikke.". Bagefter tømmer `RecipeService.delete` restedage, hvis kilde ikke længere har en ret (`clearLeftoversWithoutRecipe`). Svaret hentes efter flush med `findWithRecipes` i én forespørgsel.

Svaret (`WeekResponse` med 7 `PlanDayResponse`) bygges i servicen og har for hver dag datoen, personer, retten (`PlanRecipeResponse`: id, navn, portioner, `imageVersion`), `leftoversFromDay`, `leftoverDays`, `totalPersons` (egne personer plus restedagenes, kun på dage med en ret) og fra trin 7e `adjusted` og `needsChoice` (kun på dage med egen ret).

**Tilpas til i dag (trin 7e).** `RecipeAdjustment` er én ændring på en dag (CHOOSE, REMOVE, CHANGE, ADD). CHOOSE, REMOVE og CHANGE peger på linjen med gruppe, navn (`TextKey`) og `occurrence` (n'te linje med samme nøgle), ikke id, så en rettet opskrift beholder dagens tilpasning. `DayIngredientsCalculator` er ren beregning uden database: opskriften og dagens ændringer ind, `DayVersion` ud med alle linjer markeret (valgt, fjernet, rettet, tilføjet), de ændringer, der ikke passer længere (`stale`: linjen findes ikke, har en anden enhed, eller gruppen er ikke "vælg selv"), og `needsChoice`. I en "vælg selv"-gruppe tæller kun det valgte; intet valgt giver intet. En rettet eller tilføjet mængde er til `forPersons` (`DayIngredient.basePersons`) og skaleres til dagens personer inkl. rester. `PlanDayRequest.adjustments` skelner udeladt (uændret, som en side fra før trin 7e sender) fra en liste (erstatter) og `null` (400). `WeekPlanService.setDay` tolker alle ADD med ét katalogopslag (`IngredientParseService.parseEach`) og finder varerne med ét opslag før låsene. Beholder dagen sin ret, læses den uden lås (`PlanMealRepository.findRecipeId`) og låses FOR SHARE før ugen, og efter låsene tjekkes, at dagen stadig har den (ellers 409). Linjerne tjekkes mod dagens ret efter låsene: et `ingredientId`, der ikke er i retten, eller et `adjustmentsForRecipeId`, der ikke er dagens ret, giver 409. En tom liste på en dag uden egen ret ændrer ingenting. Skifter dagen ret, slettes tilpasningen (`deleteForMeal`). `getDay` viser én dag (`PlanDayDetail`) med kildedagens version på en restedag.

## 8. Listeberegning (trin 8)

```mermaid
classDiagram
    direction LR

    class ShoppingListCalculator {
        <<Service>>
        +calculate(List~PlanMeal~ weekMeals, Integer unknownDepartmentId) List~CalculatedLine~
        +calculate(weekMeals, components, adjustments, unknownDepartmentId) List~CalculatedLine~
    }
    class CalculatedLine {
        <<record>>
        +Integer itemId
        +String text
        +Integer departmentId
        +BigDecimal neededAmount
        +Unit neededUnit
        +Integer packages
        +String amountText
        +List~String~ recipeNames
    }

    ShoppingListCalculator ..> PlanMeal : læser dagene
    ShoppingListCalculator ..> Unit : omregner til g, ml, stk
    ShoppingListCalculator ..> CalculatedLine : giver
    ShoppingListCalculator ..> DayIngredientsCalculator : dagens version (trin 7e)
```

Ren beregning uden database, så alle regler for listen (plan-v1, regel 2-3) er unit-testet med opdigtede retter. Kun dage med en ret tæller, skaleret til egne personer plus restedagenes. Hver linje er enten en vare (`itemId`) eller en ukendt ingrediens som fri tekst under Kolonial (`text`, samme navn uden hensyn til store og små bogstaver lægges sammen). `neededAmount` er summen i basisenhed og kun sat, når mængden er én størrelse; `amountText` viser altid det hele ("3 fed", "500 g + 2 stk"). `packages` er null uden pakkestørrelse. Fra trin 7e tæller hver ret i dagens version (`DayIngredientsCalculator`): kun det valgte i en "vælg selv"-gruppe, ingen fjernede linjer, rettede mængder til `forPersons` og tilføjede linjer; "fra hvilke retter" er stadig kun rettens navn. Trin 9 fletter linjerne ind i `shopping_list_line` (afsnit 9).

## 9. Indkøbslisten gemmes (trin 9)

```mermaid
classDiagram
    direction LR

    class ShoppingList {
        <<Entity>>
        -Integer id
        -long revision
        -OffsetDateTime generatedAt
        +bumpRevision()
        +markGenerated(OffsetDateTime)
    }
    class ShoppingListLine {
        <<Entity>>
        -Integer id
        -LineSource source
        -String text
        -String textKey
        -BigDecimal neededAmount
        -Unit neededUnit
        -Integer packages
        -String amountText
        -String recipeNames
        -LineStatus status
        -boolean needsRecheck
        -OffsetDateTime updatedAt
        +generated(...)$ ShoppingListLine
        +manual(...)$ ShoppingListLine
        +refresh(text, Department, neededAmount, neededUnit, packages, amountText, recipeNames, now) boolean
        +changeStatus(LineStatus, AppUser, now)
        +displayName() String
    }
    class LineSource {
        <<enumeration>>
        GENERATED
        MANUAL
    }
    class LineStatus {
        <<enumeration>>
        OPEN
        HAVE
        BOUGHT
    }

    ShoppingList "0..1" --> "1" WeekPlan : weekPlan
    ShoppingListLine "*" --> "1" ShoppingList
    ShoppingListLine "*" --> "0..1" Item : item
    ShoppingListLine "*" --> "0..1" Department : department
    ShoppingListLine "*" --> "0..1" AppUser : updatedBy
    ShoppingListLine --> LineSource
    ShoppingListLine --> LineStatus

    class ShoppingListController {
        <<RestController>>
        +get(weekStart, sinceRevision) ResponseEntity
        +regenerate(weekStart) ShoppingListResponse
        +addLine(weekStart, ShoppingListLineRequest) ShoppingListLineResponse
        +changeStatus(id, LineStatusRequest) ShoppingListLineResponse
        +deleteLine(id)
    }
    class ShoppingListService {
        <<Service>>
        +get(weekStart, sinceRevision) Optional~ShoppingListResponse~
        +regenerate(weekStart) ShoppingListResponse
        +recalculate(WeekPlan) ShoppingList
        +addLine(weekStart, ShoppingListLineRequest) ShoppingListLineResponse
        +changeStatus(lineId, LineStatus) ShoppingListLineResponse
        +deleteLine(lineId)
    }
    class ShoppingListMerger {
        <<ren logik>>
        +merge(list, lines, calculated, items, departments, now)$ Result
    }
    class ShoppingListRepository {
        <<JpaRepository>>
        +findByWeekPlanId(weekPlanId)
        +insertIfMissing(weekPlanId)
        +findForUpdateByWeekPlanId(weekPlanId)
        +findForUpdate(id)
    }
    class ShoppingListLineRepository {
        <<JpaRepository>>
        +findByListWithItems(listId)
        +findListId(id, householdId)
        +findInList(id, listId)
    }

    ShoppingListController --> ShoppingListService
    WeekPlanService --> ShoppingListService : recalculate efter hver ændring
    ShoppingListService --> ShoppingListCalculator
    ShoppingListService ..> ShoppingListMerger
    ShoppingListService --> ShoppingListRepository
    ShoppingListService --> ShoppingListLineRepository
    ShoppingListService --> PlanMealRepository : findForShoppingList
    ShoppingListService --> RecipeAdjustmentRepository : findForWeek (trin 7e)
    ShoppingListService --> CurrentHousehold
    ShoppingListMerger ..> CalculatedLine : læser
    ShoppingListMerger ..> ShoppingListLine : opretter, opdaterer, sletter
```

**Fletning** (`ShoppingListMerger`, ren logik uden database): nøglen er varens id, eller `TextKey.of(navn)` for ukendte ingredienser (NFKC, mellemrum samlet og foldet via store til små bogstaver). Samme nøgle bruger `ShoppingListCalculator` til at lægge ens navne sammen, og den gemmes i `shopping_list_line.text_key`, som det delvise unikke indeks står på. Databasen laver altså aldrig selv små bogstaver, så Java og PostgreSQL kan ikke være uenige (fx "ΟΔΟΣ" og "οδοσ", som ellers gav 409). En genereret linje, der stadig skal bruges, opdateres med `refresh` og beholder sin status; stiger behovet på en linje med HAVE eller BOUGHT (flere pakker, ellers mere i samme enhed, ellers en ændret mængdetekst), bliver den OPEN med `needsRecheck` og uden `updatedBy`. En genereret linje, der ikke længere skal bruges, slettes. Manuelle linjer springes over. Tekst (150), mængdetekst (100) og retter (300, hele navne og ", …") afkortes, så de passer i kolonnerne, og en mængde for stor til `NUMERIC(10,3)` gemmes kun som tekst.

**Pakker:** `ShoppingListCalculator` giver `packages` null, hvis antallet er over 9.999.999 (en tastefejl som en pakkestørrelse på 0,001), så en absurd mængde aldrig giver 500. Mængdeteksten bærer så linjen.

**Revision og låse:** `recalculate` har `Propagation.MANDATORY`, fordi den antager, at ugen allerede er låst i kalderens transaktion. alt, der ændrer linjerne, henter listen med `findForUpdate...` (`SELECT ... FOR UPDATE`) og tæller `revision` op med `bumpRevision` i samme transaktion. Genberegning låser ugen først (WeekPlanService eller `regenerate`), og `addLine` gør det samme, fordi den kan oprette ugen og listen. `changeStatus` og `deleteLine` finder først listens id uden lås (`findListId`, filtreret på husstanden, ellers 404), låser listen og henter først derefter linjen (`findInList`), så en linje, som en genberegning lige har slettet, giver 404. En genberegning uden ændringer tæller ikke op.

**Dovne rækker:** `GET` opretter intet; en uge uden liste har revision 0. Listen oprettes (`insertIfMissing`) første gang en genberegning giver linjer, eller når en linje tilføjes i hånden.

**Svaret** (`ShoppingListResponse`) grupperer linjerne efter husstandens afdelinger (kun afdelinger med linjer), sorteret efter navn med dansk `Collator`. Linjer uden afdeling står under Kolonial (eller "Andet" sidst, hvis den ikke findes). `packageLabel` er varens pakkeord, kun når linjen har pakker, og `updatedBy` er initialerne på den, der sidst krydsede af.

## Fejlhåndtering (core.exception)

`ApiExceptionHandler` laver undtagelser om til ensartede svar `{message, fields}` på dansk:

| Undtagelse | HTTP |
|---|---|
| `InvalidInputException` (ét felt eller flere, fx `ingredients[3].itemId`), valideringsfejl, ulæselig JSON, forkert type i URL, multipart uden feltet `image` eller ulæselig multipart | 400 |
| `NotFoundException` (også en linje fra en anden husstand) | 404 |
| `TooLargeException` (billede over 1 MB), `MaxUploadSizeExceededException` (Springs uploadgrænse) | 413 |
| `UnsupportedFormatException` (ikke en JPEG, som serveren kan læse, eller for kompleks), `HttpMediaTypeNotSupportedException` (fx ikke multipart) | 415 |
| `ServiceBusyException` (for mange billeder omkodes på én gang), med `Retry-After: 5` | 503 |
| `ConflictException` (fx dublet-navn eller sletning af en genereret indkøbslinje), `DataIntegrityViolationException`, `ObjectOptimisticLockingFailureException` (samtidig ændring, sikkerhedsnet), `PessimisticLockingFailureException` (databasen opgav en lås, fx en deadlock; logges som WARN med SQLState) | 409 |

Alle svar fra `ApiExceptionHandler` har eksplicit `Content-Type: application/json`, så en fejl også kan skrives, når klienten har sendt `Accept: image/jpeg` (ellers ville fx en 404 på billedet blive til en 500).

401 og 403 klares af Spring Security, ikke af `ApiExceptionHandler`. Det gælder også `AccessDeniedException` fra `CurrentHousehold`.
