# Klassediagram

Java-klasserne, som de ser ud efter trin 4a. Getters, konstruktører og private hjælpemetoder er udeladt. Diagrammet er delt i fire, så det kan læses. Se [[arkitektur]] for, hvordan lagene hænger sammen, og [[domaenemodel]] for begreberne.

Pakker: `dk.rrhub.core` (husstand, login, fælles web-ting) og `dk.rrhub.madplan` (modulet).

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

## 4. Ingrediensparser

```mermaid
classDiagram
    direction LR

    class IngredientParseService {
        <<Service>>
        +parse(ingredientsText) List~ParsedIngredient~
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
```

Parseren er ren Java uden Spring og uden database. Den kan derfor testes med et katalog i hukommelsen, og det er grunden til, at den har over 300 tests. Servicen henter husstandens varer og alternative navne én gang og giver dem til parseren.

## Fejlhåndtering (core.web)

`ApiExceptionHandler` laver undtagelser om til ensartede svar `{message, fields}` på dansk:

| Undtagelse | HTTP |
|---|---|
| `InvalidInputException`, valideringsfejl, ulæselig JSON, forkert type i URL | 400 |
| `NotFoundException` | 404 |
| `ConflictException` (fx dublet-navn), `DataIntegrityViolationException` | 409 |

401 og 403 klares af Spring Security, ikke af `ApiExceptionHandler`. Det gælder også `AccessDeniedException` fra `CurrentHousehold`.
