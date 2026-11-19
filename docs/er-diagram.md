# ER-diagram

Databasens tabeller i version 1. Tabellerne øverst er bygget i `database/schema.sql`. De øvrige står i datamodellen i [[plan-v1]] og bygges i de kommende trin. Se [[domaenemodel]] for begreberne bag.

## Bygget (trin 1-7e)

```mermaid
erDiagram
    household ||--|{ app_user : "har medlemmer"
    household ||--|{ department : "har afdelinger"
    household ||--o{ item : "har varer"
    household ||--o{ item_alias : ""
    department ||--o{ item : "indeholder"
    item ||--o{ item_alias : "kaldes også"
    household ||--o{ recipe : "har opskrifter"
    recipe ||--o{ recipe_step : "trin"
    recipe ||--o{ recipe_ingredient : "ingredienser"
    recipe_step ||--o{ step_ingredient : "har"
    recipe_ingredient ||--o{ step_ingredient : "bruges i"
    item |o--o{ recipe_ingredient : "er (null = ukendt)"
    recipe |o--o{ recipe_ingredient : "del-opskrift"
    recipe ||--o| recipe_image : "billede"
    app_user |o--o{ recipe_image : "uploadet af"
    household ||--o{ week_plan : "planlægger"
    week_plan ||--o{ plan_meal : "dage hjemme"
    recipe |o--o{ plan_meal : "laves (SET NULL)"
    plan_meal |o--o{ plan_meal : "rester fra (SET NULL)"
    plan_meal ||--o{ recipe_adjustment : "tilpasset i dag (CASCADE)"
    recipe ||--o{ recipe_adjustment : "lavet til (CASCADE)"
    item |o--o{ recipe_adjustment : "tilføjet vare (SET NULL)"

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
    recipe {
        serial id PK
        int household_id FK
        varchar name
        smallint servings "1-50"
        varchar source_url "kun http(s)"
        text notes "tips"
        boolean is_favorite
        timestamptz image_updated_at "null = intet billede, ellers ?v="
        timestamptz created_at
        timestamptz updated_at
    }
    recipe_step {
        serial id PK
        int recipe_id FK "slettes med opskriften"
        smallint position "unik pr. opskrift, fra 0"
        varchar text
    }
    recipe_ingredient {
        serial id PK
        int recipe_id FK "slettes med opskriften"
        smallint position
        varchar group_name
        varchar raw_text
        varchar name
        int item_id FK "null = ukendt vare, RESTRICT"
        numeric amount_min "interval: 3-4"
        numeric amount "> 0"
        varchar unit
        varchar unit_label "fed, dåse"
        varchar note
        int component_recipe_id FK "del-opskrift, RESTRICT"
        boolean choosable "vælg selv-gruppe, kun med gruppe"
    }
    step_ingredient {
        int step_id PK,FK "slettes med trinnet"
        int ingredient_id PK,FK "slettes med ingrediensen"
    }
    recipe_image {
        int recipe_id PK,FK "slettes med opskriften"
        bytea data "1 byte - 1 MB, omkodet JPEG"
        smallint width "1-1600"
        smallint height "1-1600"
        timestamptz uploaded_at
        int uploaded_by FK "SET NULL"
    }
    week_plan {
        serial id PK
        int household_id FK
        date week_start "altid en mandag, unik pr. husstand"
    }
    plan_meal {
        serial id PK
        int week_plan_id FK "slettes med ugen"
        smallint day_of_week "1-7, mandag = 1"
        varchar meal_type "DINNER"
        smallint persons "1-20"
        int recipe_id FK "null ved rester eller tom dag"
        int leftovers_from_id FK "kildedagen ved rester"
    }
    recipe_adjustment {
        serial id PK
        int plan_meal_id FK "dagen, CASCADE"
        int recipe_id FK "retten, CASCADE"
        smallint position "rækkefølgen, unik pr. dag"
        varchar kind "CHOOSE REMOVE CHANGE ADD"
        varchar group_name "til visning"
        varchar name "til visning"
        text group_key "TextKey, tom uden gruppe; ikke ADD"
        text name_key "TextKey; ikke ADD"
        smallint occurrence "n'te linje med samme gruppe og navn"
        varchar raw_text "kun ADD"
        int item_id FK "kun ADD, SET NULL"
        numeric amount_min
        numeric amount "CHANGE og ADD"
        varchar unit "linjens enhed"
        varchar unit_label
        varchar note "kun ADD"
        smallint for_persons "1-140, CHANGE og ADD"
    }
```

## Planlagt (trin 8-9)

```mermaid
erDiagram
    week_plan ||--o| shopping_list : "giver"
    shopping_list ||--o{ shopping_list_line : "linjer"
    item |o--o{ shopping_list_line : "af"
    app_user |o--o{ shopping_list_line : "ændret af"

    week_plan {
        serial id PK "bygget, se ovenfor"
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
- **Enheder** er en CHECK-liste på `item.unit` og `recipe_ingredient.unit`. Java-enum'en `Unit` har de samme værdier.
- **Opskriftens ingredienser** har de samme regler som i Java: et interval kræver `amount_min < amount`, en enhed kræver en mængde, og enhed og ord (`unit_label`) står kun sammen ved `PK` ("1 bundt"). En vare, der bruges i en opskrift, kan ikke slettes (`RESTRICT`, 409 i API'et). Slettes et trin, mister ingrediensen bare sin kobling (`SET NULL`).
- **"Vælg selv"-grupper** (trin 7d): `choosable` er true på alle linjer i en gruppe, hvor man vælger for hver dag ("Fyld (vælg):"). CHECK sikrer, at kun en linje med gruppe kan være det; at hele gruppen er ens, tjekkes i `RecipeRequestValidator`, fordi det går på tværs af rækker. Migration `2026-11-18-vaelg-selv.sql`.
- **Del-opskrifter** (trin 6h): `component_recipe_id` peger på en anden opskrift ("1 portion guacamole"). CHECK sikrer, at linjen så har en mængde (antal gange) og ingen vare, enhed eller interval, og at en opskrift ikke bruger sig selv. Et delvist unikt indeks giver højst én linje pr. del-opskrift i hver ret. `RESTRICT`: en del-opskrift i brug kan ikke slettes (409 i API'et). At der kun er ét niveau, tjekkes i `RecipeService`, fordi det går på tværs af rækker.
- **Billedet** ligger i sin egen tabel med `recipe_id` som primærnøgle, så der højst er ét pr. ret, og så billedets bytes aldrig hentes, når opskrifter listes (`Recipe` har ingen kobling til `RecipeImage`). Det slettes sammen med retten (`ON DELETE CASCADE`) og kommer med i backuppen. `recipe.image_updated_at` er sat, når der findes en række, og bruges som `imageVersion` (`?v=`). CHECK sikrer højst 1 MB og højst 1600 px pr. side, ligesom serveren.
- **Ugeplanen** (trin 7a): `week_plan` har `UNIQUE (household_id, week_start)` og en CHECK på, at `week_start` er en mandag. Ugen oprettes først, når en dag gemmes. En dag er hjemme, når der findes en `plan_meal`; `UNIQUE (week_plan_id, day_of_week, meal_type)` giver højst ét aftensmåltid pr. dag. CHECK sikrer, at en dag ikke både har en ret og rester og ikke er rester fra sig selv, og at `persons` er 1-20. At kilden ligger tidligere i samme uge, har en ret og ikke selv er rester, tjekkes i `WeekPlanService`, fordi det går på tværs af rækker. Slettes kildedagen, bliver restedagen tom (`ON DELETE SET NULL`). Slettes en opskrift, bliver dagen tom (`ON DELETE SET NULL`, ingen 409), og `RecipeService` tømmer restedagene fra den i samme transaktion.
- **Tilpas til i dag** (trin 7e): `recipe_adjustment` har én række pr. ændring på en dag. CHOOSE, REMOVE og CHANGE peger på ingrediensen med `group_key`, `name_key` (`TextKey` regnet i Java, `''` uden gruppe) og `occurrence` (den n'te linje med samme gruppe og navn) og ikke med id, så tilpasningen overlever, at opskriften rettes. CHECK sikrer, at kun ADD har tekst, vare og note, at kun CHANGE og ADD har mængde og `for_persons`, og at CHANGE har en mængde. Et delvist unikt indeks giver højst én af hver slags pr. linje og dag. Husstanden følger dagen (`plan_meal` -> `week_plan`). Slettes dagen eller retten, forsvinder rækkerne (`CASCADE`); skifter dagen ret, sletter `WeekPlanService` dem. Slettes en vare, bliver en tilføjet linje ukendt (`SET NULL`). Migration `2026-11-19-tilpas-dag.sql`.
- **Penge** gemmes i øre som heltal, når priser kommer i v2.
- **Skemaændringer:** `schema.sql` har altid hele skemaet til en ny database. Fra 13. nov. har dev-databasen rigtige opskrifter, så hver ændring af en eksisterende tabel kommer også som en idempotent migration i `database/migrations/` (den første er `2026-11-13-del-opskrift.sql`). Tag en backup før, og brug aldrig `docker compose down -v` (se README).
