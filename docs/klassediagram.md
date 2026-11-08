# Klassediagram

Java-klasserne, som de ser ud efter trin 6b. Getters, konstruktører og private hjælpemetoder er udeladt. Diagrammet er delt i fem, så det kan læses. Se [[arkitektur]] for, hvordan lagene hænger sammen, og [[domaenemodel]] for begreberne.

Pakker: `dk.rrhub.core` (husstand, login, fælles web-ting) og `dk.rrhub.madplan` (modulet). Hvert modul er delt i MVC-pakker: `controller`, `service`, `repository`, `model` (entiteter og `Unit`) og `dto` (records til forespørgsler og svar, fx `ItemRequest`, `ItemDetail`, `DepartmentResponse`, `MeResponse`). Dertil `core.security` (Clerk, medlemsliste, SecurityConfig), `core.exception` (fejlsvar) og `madplan.parse` (opskriftsparseren). Diagrammerne viser klassenavne uden pakke; se pakketræet i [[arkitektur]].

Frontenden (trin 6a-6c: `opskrifter.js`, `opskrift.js`, `opskrift-formular.js`, `recipe-ui.js`, `recipe-text.js` og `amount.js`) er JavaScript-moduler uden klasser og er ikke med i diagrammet. Se frontend-rækkerne i [[arkitektur]].

Request-DTO'erne (`RecipeRequest`, `StepRequest`, `RecipeIngredientRequest`, `RecipeParseRequest`, `ItemRequest` og `AliasRequest`) renser deres tekster i den kompakte konstruktør med den pakke-private hjælpeklasse `Texts` (`singleLine`, `multiLine`, `singleLineOrNull`, `multiLineOrNull`): kontroltegn som NUL fjernes, og tekst på én linje får mellemrum i stedet for linjeskift. Den er ikke med i diagrammerne.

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
        +link(ingredients, steps, namesByItemId)$ List~Integer~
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
        stepIndex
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

`RecipeParseService` samler forhåndsvisningen til `POST /api/recipes/parse`: ingredienserne fra `IngredientParseService`, trin og tips fra `StepParser` (regel 8-10, °F via `FahrenheitConverter`) og koblingen fra `StepLinker` (regel 11). Hver ingrediens får et `stepIndex` eller null. `IngredientMentions` er ordreglen, som `StepLinker` bruger til at se, om et trin nævner en ingrediens. Den finder også de fede ord i trinteksten (`steps[].mentions`) ved `GET /api/recipes/{id}`, så kobling og visning altid er enige. `ingredientKey` er index i ingredienslisten; ved GET bliver det til ingrediensens id i svaret. Katalogets navne og aliasser pr. vare (`namesByItemId`) kommer fra det katalog, der allerede er hentet til ingrediensparseren, så der er intet ekstra databaseopslag. De bruges som ekstra navne ("fløden" for Piskefløde) og som kendte ord, så "peber" ikke matcher "peberfrugten". GET giver `IngredientMentions.find` de samme aliasser (`Target.otherNames`) og kendte navne, så de fede ord passer med koblingen (se afsnit 5).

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
        +unknownCount() int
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
    }

    Recipe "*" --> "1" Household
    Recipe "1" *-- "*" RecipeStep : steps
    Recipe "1" *-- "*" RecipeIngredient : ingredients
    RecipeIngredient "*" --> "0..1" Item : item
    RecipeIngredient "*" --> "0..1" RecipeStep : step
    RecipeIngredient --> Unit

    class RecipeController {
        <<RestController /api/recipes>>
        +parse(RecipeParseRequest) RecipeParseResponse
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
        +findWithIngredients(id, householdId)
        +search(householdId, pattern, favorite)
        +countUnknownByRecipe(householdId)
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
```

`Recipe` ejer sine trin og ingredienser (`cascade` og `orphanRemoval`), og begge lister er sorteret efter `position`, der starter ved 0. En ingrediens peger på højst ét trin (`step_id`) og på en vare, eller på ingen vare, når den er ukendt. `PUT` tømmer begge lister, flusher (så de gamle trin er slettet, før de nye rammer `UNIQUE (recipe_id, position)`), lægger de nye trin på og flusher igen, før ingredienserne lægges på. Så indsættes `step_id` med det samme. Det hele sker i én transaktion, og `stepIndex` i forespørgslen bliver til det tilsvarende `RecipeStep`. Ret, favorit og slet henter opskriften med `findForUpdate` (`SELECT ... FOR UPDATE`), så to samtidige ændringer af samme opskrift venter på hinanden, og den sidste vinder.

Rettede koblinger til trin (trin 6c) kræver ingen ændring her: formularen sender sit `stepIndex` pr. ingrediens som før. Den husker selv rettelserne på tværs af tolkninger og ved redigering ud fra ingrediensens gruppe + `rawText` og trinnets tekst (`applyStepOverrides` og `overridesFromSaved` i `recipe-text.js`).

Valideringen sker i to lag. Bean Validation på `RecipeRequest` tjekker længder og grænser, og `RecipeRequestValidator` tjekker reglerne på tværs af felter (interval, enhed og ord, `stepIndex`) med felt-stier som `ingredients[3].stepIndex`. Servicen tjekker, at hver `itemId` hører til husstanden, i ét opslag.

Ved `GET` regner servicen de fede ord ud med `IngredientMentions.find` for de ingredienser, der er koblet til hvert trin. Varens navn og aliasser (`Target.otherNames`) og katalogets kendte navne kommer fra ét katalogopslag (`IngredientParseService.catalogNames`), så de fede ord følger samme regel som koblingen. Svarene (`RecipeDetail`, `RecipeSummary`) bygges i servicen, inden transaktionen slutter.

## Fejlhåndtering (core.exception)

`ApiExceptionHandler` laver undtagelser om til ensartede svar `{message, fields}` på dansk:

| Undtagelse | HTTP |
|---|---|
| `InvalidInputException` (ét felt eller flere, fx `ingredients[3].itemId`), valideringsfejl, ulæselig JSON, forkert type i URL | 400 |
| `NotFoundException` | 404 |
| `ConflictException` (fx dublet-navn), `DataIntegrityViolationException`, `ObjectOptimisticLockingFailureException` (samtidig ændring, sikkerhedsnet) | 409 |

401 og 403 klares af Spring Security, ikke af `ApiExceptionHandler`. Det gælder også `AccessDeniedException` fra `CurrentHousehold`.
