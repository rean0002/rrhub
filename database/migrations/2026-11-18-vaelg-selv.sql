-- "Vælg selv"-grupper (trin 7d): en ingrediensgruppe kan markeres som "vælg selv" ("Fyld (vælg):"), til en database,
-- der allerede er i brug. Samme ændring står i database/schema.sql til nye databaser.
--
-- Tag en backup først (se README), og kør så:
-- Docker:  docker compose exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < database/migrations/2026-11-18-vaelg-selv.sql
-- pgAdmin: åbn filen i Query Tool på rrhub-databasen og tryk F5
--
-- Filen kan køres flere gange uden at gøre skade. Den rører ingen eksisterende data: alle linjer får choosable false,
-- og det opfylder den nye regel. Alt sker i én transaktion, så en fejl ændrer ingenting.
--
-- Rækkefølge ved deploy: kør migrationen, og start derefter den nye app. Den gamle app kender ikke kolonnen og kører
-- videre uden fejl (standardværdien false). Den nye app starter ikke før migrationen (ddl-auto=validate kræver
-- kolonnen). En side, der var åben før opdateringen, får "Siden er forældet" ved gem.
--
-- Tilbage til den gamle version: den gamle app virker med kolonnen. Vil man fjerne den:
-- ALTER TABLE recipe_ingredient DROP COLUMN choosable;  (markeringen "vælg selv" går tabt, linjerne bliver)

BEGIN;

-- Linjen hører til en "vælg selv"-gruppe. Ens for alle linjer i gruppen (tjekkes i appen)
ALTER TABLE recipe_ingredient
    ADD COLUMN IF NOT EXISTS choosable BOOLEAN NOT NULL DEFAULT false;

DO $$
BEGIN
    -- Kun en gruppe kan være "vælg selv"
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'recipe_ingredient_choosable_group_check'
                     AND conrelid = 'recipe_ingredient'::regclass) THEN
        ALTER TABLE recipe_ingredient ADD CONSTRAINT recipe_ingredient_choosable_group_check
            CHECK (NOT choosable OR group_name IS NOT NULL);
    END IF;
END
$$;

COMMIT;
