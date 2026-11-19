-- =====================================================================
-- RRhub – databaseskema (PostgreSQL 16)
-- Køres automatisk af docker compose, første gang databasen er tom.
-- Filen kan køres igen uden fejl (IF NOT EXISTS / ON CONFLICT DO NOTHING), men den ændrer ikke tabeller, der
-- allerede findes. Ændringer af en eksisterende tabel kommer derfor også som en idempotent migration i
-- database/migrations/ (se README).
-- =====================================================================

-- ---------------------------------------------------------------------
-- household: husstanden. Alle data hører til en husstand.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS household (
    id              SERIAL       PRIMARY KEY,
    name            VARCHAR(100) NOT NULL,
    default_persons SMALLINT     NOT NULL DEFAULT 2 CHECK (default_persons BETWEEN 1 AND 20)
);

-- ---------------------------------------------------------------------
-- app_user: et medlem af husstanden. Clerk-id og initialer kommer fra .env (trin 2).
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS app_user (
    id            SERIAL      PRIMARY KEY,
    household_id  INTEGER     NOT NULL REFERENCES household(id),
    clerk_user_id VARCHAR(64) NOT NULL UNIQUE,
    initials      VARCHAR(3)  NOT NULL,           -- vises som "Købt af B"
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------
-- department: afdelinger i butikken, som indkøbslisten sorteres efter.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS department (
    id           SERIAL      PRIMARY KEY,
    household_id INTEGER     NOT NULL REFERENCES household(id),
    name         VARCHAR(50) NOT NULL,
    sort_order   SMALLINT    NOT NULL,
    UNIQUE (household_id, name)
);

-- ---------------------------------------------------------------------
-- item: en vare i husstandens katalog. unit er pakkens enhed (se Unit.java).
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS item (
    id            SERIAL        PRIMARY KEY,
    household_id  INTEGER       NOT NULL REFERENCES household(id),
    name          VARCHAR(100)  NOT NULL,
    department_id INTEGER       NOT NULL REFERENCES department(id),
    unit          VARCHAR(5)    NOT NULL
                  CHECK (unit IN ('G', 'KG', 'ML', 'DL', 'L', 'SPSK', 'TSK', 'STK', 'PK')),
    package_size  NUMERIC(10,3) NULL CHECK (package_size > 0),
    package_label VARCHAR(20)   NULL,             -- "bakke", "dåse", "pose": "Ændret til 2 bakker"
    is_staple     BOOLEAN       NOT NULL DEFAULT false  -- basisvare: kommer aldrig automatisk på listen
);
-- Samme navn må kun findes én gang pr. husstand, uanset store og små bogstaver
CREATE UNIQUE INDEX IF NOT EXISTS item_household_name_uq ON item (household_id, lower(name));

-- ---------------------------------------------------------------------
-- item_alias: andre navne for en vare ("fløde" -> "Piskefløde 38%"). Slettes sammen med varen.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS item_alias (
    id           SERIAL       PRIMARY KEY,
    household_id INTEGER      NOT NULL REFERENCES household(id),
    alias        VARCHAR(100) NOT NULL,
    item_id      INTEGER      NOT NULL REFERENCES item(id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX IF NOT EXISTS item_alias_household_alias_uq ON item_alias (household_id, lower(alias));
CREATE INDEX IF NOT EXISTS item_alias_item_idx ON item_alias (item_id);

-- ---------------------------------------------------------------------
-- recipe: en ret. Trin og ingredienser slettes sammen med den.
-- image_updated_at bruges af billedet (trin 6d): NULL = intet billede, ellers ?v= til cache.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS recipe (
    id               SERIAL       PRIMARY KEY,
    household_id     INTEGER      NOT NULL REFERENCES household(id),
    name             VARCHAR(150) NOT NULL,
    servings         SMALLINT     NOT NULL CHECK (servings BETWEEN 1 AND 50),
    source_url       VARCHAR(500) NULL CHECK (source_url ~ '^https?://'),
    notes            TEXT         NULL,             -- tips til sidst
    is_favorite      BOOLEAN      NOT NULL DEFAULT false,
    image_updated_at TIMESTAMPTZ  NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    updated_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS recipe_household_idx ON recipe (household_id);

-- ---------------------------------------------------------------------
-- recipe_step: et trin i fremgangsmåden. position starter ved 0.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS recipe_step (
    id        SERIAL        PRIMARY KEY,
    recipe_id INTEGER       NOT NULL REFERENCES recipe(id) ON DELETE CASCADE,
    position  SMALLINT      NOT NULL,
    text      VARCHAR(2000) NOT NULL,
    UNIQUE (recipe_id, position)
);

-- ---------------------------------------------------------------------
-- recipe_ingredient: en ingrediens. item_id NULL = ukendt vare (kan kobles senere).
-- Interval "3-4" giver amount_min 3 og amount 4. "1 bundt koriander": unit PK og unit_label 'bundt'.
-- Trinene, ingrediensen bruges i, står i step_ingredient (en ingrediens kan stå ved flere trin).
-- component_recipe_id (trin 6h): linjen er en del-opskrift ("1 portion guacamole"). amount er antal gange (1, 0,5, 2),
-- unit er NULL og unit_label 'portion'. Kun ét niveau (tjekkes i RecipeService). RESTRICT: en del-opskrift i brug kan
-- ikke slettes (RecipeService giver 409 først). Ændringer her kommer også som migration i database/migrations/.
-- choosable (trin 7d): linjen hører til en "vælg selv"-gruppe ("Fyld (vælg):"). Kun på en linje med gruppe, og ens for
-- alle linjer i samme gruppe (tjekkes i RecipeRequestValidator). Migration 2026-11-18-vaelg-selv.sql.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS recipe_ingredient (
    id         SERIAL        PRIMARY KEY,
    recipe_id  INTEGER       NOT NULL REFERENCES recipe(id) ON DELETE CASCADE,
    position   SMALLINT      NOT NULL,
    group_name VARCHAR(60)   NULL,                 -- "Sauce", "Desuden"
    raw_text   VARCHAR(200)  NOT NULL,             -- kun sin egen del af en "+"-linje
    name       VARCHAR(100)  NOT NULL,             -- tolket navn
    item_id    INTEGER       NULL REFERENCES item(id) ON DELETE RESTRICT,
    amount_min NUMERIC(10,3) NULL,
    amount     NUMERIC(10,3) NULL CHECK (amount > 0),
    unit       VARCHAR(5)    NULL
               CHECK (unit IN ('G', 'KG', 'ML', 'DL', 'L', 'SPSK', 'TSK', 'STK', 'PK')),
    unit_label VARCHAR(20)   NULL,                 -- "fed", "skiver", "knivspids", "dåse"
    note       VARCHAR(100)  NULL,
    component_recipe_id INTEGER NULL REFERENCES recipe(id) ON DELETE RESTRICT,
    choosable  BOOLEAN       NOT NULL DEFAULT false, -- "vælg selv"-gruppe (trin 7d)
    CHECK (amount_min IS NULL OR (amount_min > 0 AND amount IS NOT NULL AND amount_min < amount)),
    CHECK (unit IS NULL OR amount IS NOT NULL),
    CHECK (unit IS NULL OR unit_label IS NULL OR unit = 'PK'),
    -- En del-opskrift har antal gange og ingen vare, enhed eller interval
    CONSTRAINT recipe_ingredient_component_check CHECK (component_recipe_id IS NULL
        OR (item_id IS NULL AND unit IS NULL AND amount IS NOT NULL AND amount_min IS NULL)),
    CONSTRAINT recipe_ingredient_component_self_check CHECK (component_recipe_id <> recipe_id),
    -- Kun en gruppe kan være "vælg selv"
    CONSTRAINT recipe_ingredient_choosable_group_check CHECK (NOT choosable OR group_name IS NOT NULL)
);
CREATE INDEX IF NOT EXISTS recipe_ingredient_recipe_idx ON recipe_ingredient (recipe_id);
CREATE INDEX IF NOT EXISTS recipe_ingredient_item_idx ON recipe_ingredient (item_id);
-- Samme del-opskrift højst én gang pr. ret, og opslag "hvilke retter bruger guacamole?" (sletning, 409)
CREATE UNIQUE INDEX IF NOT EXISTS recipe_ingredient_component_uq ON recipe_ingredient (recipe_id, component_recipe_id)
    WHERE component_recipe_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS recipe_ingredient_component_idx ON recipe_ingredient (component_recipe_id);

-- ---------------------------------------------------------------------
-- step_ingredient: hvilke trin en ingrediens bruges i. En ingrediens kan stå ved flere trin ("skær løget" og
-- "kom løget i gryden"), og et trin kan have flere ingredienser. Trin og ingrediens hører til samme opskrift
-- (tjekkes i Recipe.addIngredient). Slettes trinnet eller ingrediensen, forsvinder koblingen (CASCADE).
-- Erstatter recipe_ingredient.step_id (migration 2026-11-18-ingrediens-flere-trin.sql).
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS step_ingredient (
    step_id       INTEGER NOT NULL REFERENCES recipe_step(id) ON DELETE CASCADE,
    ingredient_id INTEGER NOT NULL REFERENCES recipe_ingredient(id) ON DELETE CASCADE,
    PRIMARY KEY (step_id, ingredient_id)
);
CREATE INDEX IF NOT EXISTS step_ingredient_ingredient_idx ON step_ingredient (ingredient_id);

-- ---------------------------------------------------------------------
-- recipe_image: rettens ene billede (trin 6d). Altid en JPEG, som serveren selv har omkodet, så der
-- ikke er EXIF eller GPS i den. Slettes sammen med retten. recipe.image_updated_at er sat, når der
-- findes en række her. Egen tabel, så billedet aldrig hentes, når opskrifter listes.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS recipe_image (
    recipe_id   INTEGER     PRIMARY KEY REFERENCES recipe(id) ON DELETE CASCADE,
    data        BYTEA       NOT NULL CHECK (octet_length(data) BETWEEN 1 AND 1048576),
    width       SMALLINT    NOT NULL CHECK (width BETWEEN 1 AND 1600),
    height      SMALLINT    NOT NULL CHECK (height BETWEEN 1 AND 1600),
    uploaded_at TIMESTAMPTZ NOT NULL,
    uploaded_by INTEGER     NULL REFERENCES app_user(id) ON DELETE SET NULL
);

-- ---------------------------------------------------------------------
-- week_plan: en uge i husstandens madplan (trin 7a). Oprettes først, når en dag i ugen gemmes.
-- week_start er altid en mandag.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS week_plan (
    id           SERIAL  PRIMARY KEY,
    household_id INTEGER NOT NULL REFERENCES household(id),
    week_start   DATE    NOT NULL CHECK (EXTRACT(ISODOW FROM week_start) = 1),
    UNIQUE (household_id, week_start)
);

-- ---------------------------------------------------------------------
-- plan_meal: et måltid i ugen (trin 7a). Findes rækken, er man hjemme den dag; ellers er man ude.
-- Kun aftensmad i v1 (meal_type 'DINNER'). En dag har enten en ret, rester eller ingen af delene
-- (hjemme, men intet valgt endnu). Rester peger på en tidligere dag i samme uge med en ret, som ikke
-- selv er rester (tjekkes i WeekPlanService). Slettes kildedagen, bliver restedagen tom (SET NULL).
-- Slettes en opskrift, bliver dagen tom (SET NULL), og dens restedage tømmes af RecipeService.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS plan_meal (
    id                SERIAL      PRIMARY KEY,
    week_plan_id      INTEGER     NOT NULL REFERENCES week_plan(id) ON DELETE CASCADE,
    day_of_week       SMALLINT    NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),   -- 1 = mandag
    meal_type         VARCHAR(10) NOT NULL DEFAULT 'DINNER' CHECK (meal_type IN ('DINNER')),
    persons           SMALLINT    NOT NULL CHECK (persons BETWEEN 1 AND 20),
    recipe_id         INTEGER     NULL REFERENCES recipe(id) ON DELETE SET NULL,
    leftovers_from_id INTEGER     NULL REFERENCES plan_meal(id) ON DELETE SET NULL,
    CHECK (recipe_id IS NULL OR leftovers_from_id IS NULL),
    CHECK (leftovers_from_id <> id),
    UNIQUE (week_plan_id, day_of_week, meal_type)
);
CREATE INDEX IF NOT EXISTS plan_meal_recipe_idx ON plan_meal (recipe_id);
CREATE INDEX IF NOT EXISTS plan_meal_leftovers_from_idx ON plan_meal (leftovers_from_id);

-- ---------------------------------------------------------------------
-- recipe_adjustment: dagens tilpasning af retten (trin 7e), uden at opskriften ændres. Én række pr. ændring:
--   CHOOSE  en linje i en "vælg selv"-gruppe er valgt (kun det valgte tæller; intet valgt = intet fra gruppen)
--   REMOVE  linjen er fjernet i dag
--   CHANGE  ny mængde (amount_min/amount) til for_persons personer, i linjens enhed (unit/unit_label)
--   ADD     en ekstra linje (raw_text tolket som i formularen), evt. koblet til en vare
-- CHOOSE, REMOVE og CHANGE peger på ingrediensen med gruppe og navn (group_key/name_key = TextKey.java i Java, ''
-- uden gruppe) og occurrence (0 = første linje med den gruppe og det navn, 1 = anden, ...), ikke med id, fordi en
-- rettet opskrift får nye ingrediens-id'er. Findes linjen ikke længere, eller har
-- den fået en anden enhed, ignoreres rækken og vises som "findes ikke længere". group_name/name er teksten til den
-- visning. Mængder gemmes som skrevet og skaleres til dagens personer inkl. rester: amount × personer / for_persons.
-- Husstanden følger dagen (plan_meal -> week_plan). Slettes dagen eller retten, forsvinder rækkerne (CASCADE). Skifter
-- dagen ret, sletter WeekPlanService dem; recipe_id er retten, de er lavet til, så de aldrig gælder en anden ret.
-- Slettes en vare, bliver en tilføjet linje en ukendt vare (SET NULL). Migration 2026-11-19-tilpas-dag.sql.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS recipe_adjustment (
    id           SERIAL        PRIMARY KEY,
    plan_meal_id INTEGER       NOT NULL REFERENCES plan_meal(id) ON DELETE CASCADE,
    recipe_id    INTEGER       NOT NULL REFERENCES recipe(id) ON DELETE CASCADE,
    position     SMALLINT      NOT NULL CHECK (position >= 0),      -- rækkefølgen, som den blev sendt
    kind         VARCHAR(10)   NOT NULL CHECK (kind IN ('CHOOSE', 'REMOVE', 'CHANGE', 'ADD')),
    group_name   VARCHAR(60)   NULL,                                -- som skrevet i opskriften, til visning
    name         VARCHAR(100)  NOT NULL,                            -- ingrediensens navn (ADD: det tolkede navn)
    group_key    TEXT          NULL,                                -- TextKey af gruppen, '' uden gruppe; ikke ved ADD
    name_key     TEXT          NULL,                                -- TextKey af navnet; ikke ved ADD
    occurrence   SMALLINT      NOT NULL DEFAULT 0 CHECK (occurrence >= 0),  -- n'te linje med samme gruppe og navn
    raw_text     VARCHAR(200)  NULL,                                -- ADD: linjen som skrevet, fx "1 dåse majs"
    item_id      INTEGER       NULL REFERENCES item(id) ON DELETE SET NULL,  -- ADD: varen, NULL = ukendt
    amount_min   NUMERIC(10,3) NULL,
    amount       NUMERIC(10,3) NULL CHECK (amount > 0),
    unit         VARCHAR(5)    NULL
                 CHECK (unit IN ('G', 'KG', 'ML', 'DL', 'L', 'SPSK', 'TSK', 'STK', 'PK')),
    unit_label   VARCHAR(20)   NULL,                                -- "fed", "dåse", "portion"
    note         VARCHAR(100)  NULL,                                -- ADD
    for_persons  SMALLINT      NULL CHECK (for_persons BETWEEN 1 AND 140),  -- 7 dage × 20 personer
    CONSTRAINT recipe_adjustment_target_check CHECK ((kind = 'ADD') = (group_key IS NULL AND name_key IS NULL)
        AND (kind = 'ADD' OR (group_key IS NOT NULL AND name_key IS NOT NULL))),
    CONSTRAINT recipe_adjustment_add_check CHECK ((kind = 'ADD') = (raw_text IS NOT NULL)
        AND (kind = 'ADD' OR (item_id IS NULL AND note IS NULL))),
    CONSTRAINT recipe_adjustment_fields_check CHECK (
        CASE kind
            WHEN 'CHANGE' THEN amount IS NOT NULL AND for_persons IS NOT NULL
            WHEN 'ADD' THEN for_persons IS NOT NULL
            ELSE amount IS NULL AND amount_min IS NULL AND unit IS NULL AND unit_label IS NULL AND for_persons IS NULL
        END),
    CHECK (amount_min IS NULL OR (amount_min > 0 AND amount IS NOT NULL AND amount_min < amount)),
    CHECK (unit IS NULL OR amount IS NOT NULL),
    UNIQUE (plan_meal_id, position)
);
CREATE INDEX IF NOT EXISTS recipe_adjustment_recipe_idx ON recipe_adjustment (recipe_id);
CREATE INDEX IF NOT EXISTS recipe_adjustment_item_idx ON recipe_adjustment (item_id);
-- Højst én af hver slags pr. linje og dag (CHOOSE og CHANGE på samme linje må gerne stå sammen). occurrence skiller
-- to linjer med samme gruppe og navn ad ("2 fed hvidløg" i dejen og "1 fed hvidløg" senere i samme gruppe)
CREATE UNIQUE INDEX IF NOT EXISTS recipe_adjustment_target_uq
    ON recipe_adjustment (plan_meal_id, kind, group_key, name_key, occurrence) WHERE kind <> 'ADD';

-- ---------------------------------------------------------------------
-- shopping_list: ugens indkøbsliste (trin 9). Én pr. uge, oprettes første gang listen får en linje.
-- revision tælles op i samme transaktion ved hver ændring af listens linjer; klienten poller med
-- ?sinceRevision=n og får 204, når den er uændret. Rækken låses (FOR UPDATE) af alle, der ændrer linjerne.
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS shopping_list (
    id           SERIAL      PRIMARY KEY,
    week_plan_id INTEGER     NOT NULL UNIQUE REFERENCES week_plan(id) ON DELETE CASCADE,
    revision     BIGINT      NOT NULL DEFAULT 0,
    generated_at TIMESTAMPTZ NULL
);

-- ---------------------------------------------------------------------
-- shopping_list_line: en linje på listen. GENERATED kommer fra ugeplanen og flettes ved hver planændring
-- (pr. vare, eller pr. text_key for ukendte ingredienser uden vare). MANUAL er tilføjet i hånden og røres aldrig
-- af genberegningen. item_id RESTRICT: en vare på en liste kan ikke slettes (ItemService giver 409).
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS shopping_list_line (
    id               SERIAL        PRIMARY KEY,
    shopping_list_id INTEGER       NOT NULL REFERENCES shopping_list(id) ON DELETE CASCADE,
    source           VARCHAR(10)   NOT NULL CHECK (source IN ('GENERATED', 'MANUAL')),
    item_id          INTEGER       NULL REFERENCES item(id),
    text             VARCHAR(150)  NULL,
    text_key         TEXT          NULL,           -- nøglen for ukendte navne, regnet ud i Java (TextKey.java)
    department_id    INTEGER       NULL REFERENCES department(id),
    needed_amount    NUMERIC(10,3) NULL,
    needed_unit      VARCHAR(5)    NULL
                     CHECK (needed_unit IN ('G', 'KG', 'ML', 'DL', 'L', 'SPSK', 'TSK', 'STK', 'PK')),
    packages         INTEGER       NULL,
    amount_text      VARCHAR(100)  NULL,           -- fx "500 g + 2 stk" eller "3 fed"
    recipe_names     VARCHAR(300)  NULL,           -- fx "Testgryde, Testsuppe"
    status           VARCHAR(10)   NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'HAVE', 'BOUGHT')),
    needs_recheck    BOOLEAN       NOT NULL DEFAULT false,
    updated_at       TIMESTAMPTZ   NULL,
    updated_by       INTEGER       NULL REFERENCES app_user(id) ON DELETE SET NULL,
    CHECK (item_id IS NOT NULL OR text IS NOT NULL),
    -- text_key findes præcis på genererede linjer uden vare
    CHECK ((source = 'GENERATED' AND item_id IS NULL) = (text_key IS NOT NULL))
);
CREATE INDEX IF NOT EXISTS shopping_list_line_list_idx ON shopping_list_line (shopping_list_id);
CREATE INDEX IF NOT EXISTS shopping_list_line_item_idx ON shopping_list_line (item_id);
-- Højst én genereret linje pr. vare og pr. ukendt navn på hver liste. Navnets nøgle (text_key) regnes ud i Java og
-- ikke med lower(), fordi Java og PostgreSQL ikke altid er enige om små bogstaver (fx "ΟΔΟΣ" og "οδοσ").
CREATE UNIQUE INDEX IF NOT EXISTS shopping_list_line_item_uq ON shopping_list_line (shopping_list_id, item_id)
    WHERE source = 'GENERATED' AND item_id IS NOT NULL;
CREATE UNIQUE INDEX IF NOT EXISTS shopping_list_line_text_uq ON shopping_list_line (shopping_list_id, text_key)
    WHERE source = 'GENERATED' AND item_id IS NULL;

-- ---------------------------------------------------------------------
-- Startdata: én husstand og de 10 afdelinger i butikkens rækkefølge
-- ---------------------------------------------------------------------
INSERT INTO household (name)
SELECT 'Husstand'
WHERE NOT EXISTS (SELECT 1 FROM household);

INSERT INTO department (household_id, name, sort_order)
SELECT h.id, d.name, d.sort_order
FROM (SELECT id FROM household ORDER BY id LIMIT 1) h
CROSS JOIN (VALUES
    ('Frugt & grønt', 1),
    ('Brød',          2),
    ('Køl',           3),
    ('Kød & fisk',    4),
    ('Mejeri',        5),
    ('Kolonial',      6),
    ('Konserves',     7),
    ('Krydderier',    8),
    ('Frost',         9),
    ('Husholdning',  10)
) AS d(name, sort_order)
ON CONFLICT (household_id, name) DO NOTHING;

-- Vand er en basisvare under Kolonial, så "Vand til at dække kødet" kan kobles uden at komme på listen
INSERT INTO item (household_id, name, department_id, unit, is_staple)
SELECT d.household_id, 'Vand', d.id, 'L', true
FROM department d
WHERE d.name = 'Kolonial'
  AND d.household_id = (SELECT id FROM household ORDER BY id LIMIT 1)
ON CONFLICT DO NOTHING;
