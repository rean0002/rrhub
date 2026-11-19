-- Tilpas til i dag (trin 7e): tabellen recipe_adjustment med dagens valg af fyld, fjernede linjer, rettede mængder og
-- tilføjede linjer, til en database, der allerede er i brug. Samme tabel står i database/schema.sql til nye databaser.
--
-- Tag en backup først (se README), og kør så:
-- Docker:  docker compose exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < database/migrations/2026-11-19-tilpas-dag.sql
-- pgAdmin: åbn filen i Query Tool på rrhub-databasen og tryk F5
--
-- Filen kan køres flere gange uden at gøre skade. Den opretter kun en ny, tom tabel og rører ingen eksisterende data.
-- Alt sker i én transaktion, så en fejl ændrer ingenting.
--
-- OBS: fra trin 7e tæller kun det valgte i en "vælg selv"-gruppe på indkøbslisten. En dag med en ret med en
-- "vælg selv"-gruppe, hvor intet er valgt, får derfor ikke gruppens varer på listen ved næste planændring eller
-- "Opdater liste". Afkrydsede linjer, der ikke længere er brug for, forsvinder som ved enhver planændring.
-- Derfor deployes trin 7e sammen med 7f og 7g (arket, hvor fyldet vælges), ikke alene.
--
-- Rækkefølge ved deploy: kør migrationen, og start derefter den nye app. Den gamle app kender ikke tabellen og kører
-- videre uden fejl. Den nye app starter ikke før migrationen (ddl-auto=validate kræver tabellen). En ugeplan, der var
-- åben før opdateringen, sender ikke "adjustments" og ændrer derfor ikke dagens tilpasning.
--
-- Tilbage til den gamle version: den gamle app virker med tabellen. Vil man fjerne den:
-- DROP TABLE recipe_adjustment;  (dagenes tilpasninger går tabt; opskrifter og planer bliver)

BEGIN;

CREATE TABLE IF NOT EXISTS recipe_adjustment (
    id           SERIAL        PRIMARY KEY,
    plan_meal_id INTEGER       NOT NULL REFERENCES plan_meal(id) ON DELETE CASCADE,
    recipe_id    INTEGER       NOT NULL REFERENCES recipe(id) ON DELETE CASCADE,
    position     SMALLINT      NOT NULL CHECK (position >= 0),
    kind         VARCHAR(10)   NOT NULL CHECK (kind IN ('CHOOSE', 'REMOVE', 'CHANGE', 'ADD')),
    group_name   VARCHAR(60)   NULL,
    name         VARCHAR(100)  NOT NULL,
    group_key    TEXT          NULL,
    name_key     TEXT          NULL,
    occurrence   SMALLINT      NOT NULL DEFAULT 0 CHECK (occurrence >= 0),
    raw_text     VARCHAR(200)  NULL,
    item_id      INTEGER       NULL REFERENCES item(id) ON DELETE SET NULL,
    amount_min   NUMERIC(10,3) NULL,
    amount       NUMERIC(10,3) NULL CHECK (amount > 0),
    unit         VARCHAR(5)    NULL
                 CHECK (unit IN ('G', 'KG', 'ML', 'DL', 'L', 'SPSK', 'TSK', 'STK', 'PK')),
    unit_label   VARCHAR(20)   NULL,
    note         VARCHAR(100)  NULL,
    for_persons  SMALLINT      NULL CHECK (for_persons BETWEEN 1 AND 140),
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
CREATE UNIQUE INDEX IF NOT EXISTS recipe_adjustment_target_uq
    ON recipe_adjustment (plan_meal_id, kind, group_key, name_key, occurrence) WHERE kind <> 'ADD';

COMMIT;
