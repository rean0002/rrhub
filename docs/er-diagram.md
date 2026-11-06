# ER-diagram

Databasens tabeller i version 1. Tabellerne øverst er bygget i `database/schema.sql`. De øvrige står i datamodellen i [[plan-v1]] og bygges i de kommende trin. Se [[domaenemodel]] for begreberne bag.

## Bygget (trin 1-3)

```mermaid
erDiagram
    household ||--|{ app_user : "har medlemmer"
    household ||--|{ department : "har afdelinger"
    household ||--o{ item : "har varer"
    household ||--o{ item_alias : ""
    department ||--o{ item : "indeholder"
    item ||--o{ item_alias : "kaldes også"

    household {
        serial id PK
        varchar name
        smallint default_persons "1-20, standard 2"
    }
    app_user {
        serial id PK
        int household_id FK
        varchar clerk_user_id UK "kun fra .env"
        varchar initials "1-3 bogstaver"
        timestamptz created_at
    }
    department {
        serial id PK
        int household_id FK
        varchar name "unik pr. husstand"
        smallint sort_order
    }
    item {
        serial id PK
        int household_id FK
        varchar name "unik pr. husstand, uden forskel på store/små"
        int department_id FK
        varchar unit "G KG ML DL L SPSK TSK STK PK"
        numeric package_size "> 0 eller null"
        varchar package_label "dåse, pose, bakke"
        boolean is_staple "basisvare"
    }
    item_alias {
        serial id PK
        int household_id FK
        varchar alias "unik pr. husstand"
        int item_id FK "slettes med varen"
    }
```

## Planlagt (trin 5-9)

```mermaid
erDiagram
    recipe ||--o{ recipe_step : "trin"
    recipe ||--o{ recipe_ingredient : "ingredienser"
    recipe ||--o| recipe_image : "billede"
    recipe_step |o--o{ recipe_ingredient : "bruges i"
    item |o--o{ recipe_ingredient : "er (null = ukendt)"
    week_plan ||--o{ plan_meal : "dage hjemme"
    recipe |o--o{ plan_meal : "laves"
    plan_meal |o--o{ plan_meal : "rester fra"
    week_plan ||--o| shopping_list : "giver"
    shopping_list ||--o{ shopping_list_line : "linjer"
    item |o--o{ shopping_list_line : "af"
    app_user |o--o{ shopping_list_line : "ændret af"

    recipe {
        serial id PK
        int household_id FK
        varchar name
        smallint servings
        varchar source_url "kun http(s)"
        text notes "tips"
        boolean is_favorite
        timestamptz image_updated_at
    }
    recipe_step {
        serial id PK
        int recipe_id FK
        smallint position
        varchar text
    }
    recipe_ingredient {
        serial id PK
        int recipe_id FK
        smallint position
        varchar group_name
        varchar raw_text
        varchar name
        int item_id FK "null = ukendt vare"
        numeric amount_min "interval: 3-4"
        numeric amount
        varchar unit
        varchar unit_label "fed, dåse"
        varchar note
        int step_id FK
    }
    recipe_image {
        int recipe_id PK
        bytea data "højst 1 MB JPEG"
        smallint width
        smallint height
    }
    week_plan {
        serial id PK
        int household_id FK
        date week_start "altid en mandag"
    }
    plan_meal {
        serial id PK
        int week_plan_id FK
        smallint day_of_week "1-7"
        varchar meal_type "DINNER"
        smallint persons
        int recipe_id FK
        int leftovers_from_id FK
    }
    shopping_list {
        serial id PK
        int week_plan_id FK
        bigint revision
    }
    shopping_list_line {
        serial id PK
        int shopping_list_id FK
        varchar source "GENERATED eller MANUAL"
        int item_id FK
        varchar text "fri tekst"
        numeric needed_amount
        int packages
        varchar recipe_names
        varchar status "OPEN HAVE BOUGHT"
        boolean needs_recheck
        int updated_by FK
    }
```

## Vigtige regler i databasen

- **Husstand:** alle rodtabeller har `household_id`, og alle opslag i koden filtrerer på den.
- **Unikke navne** uden forskel på store og små bogstaver: `UNIQUE INDEX (household_id, lower(name))` på `item` og `lower(alias)` på `item_alias`. Reglen om, at et alias ikke må være en anden vares navn, tjekkes i koden, fordi den går på tværs af to tabeller.
- **Enheder** er en CHECK-liste. Java-enum'en `Unit` har de samme værdier.
- **Penge** gemmes i øre som heltal, når priser kommer i v2.
- **Skemaændringer:** indtil første deploy rettes kun `schema.sql`, og den lokale database nulstilles med `docker compose down -v`. Efter deploy kommer ændringer som migrationer i `database/migrations/`.
