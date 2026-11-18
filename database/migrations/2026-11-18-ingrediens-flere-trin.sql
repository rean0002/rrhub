-- Samme ingrediens ved flere trin: koblingen mellem trin og ingrediens flyttes fra recipe_ingredient.step_id (højst
-- ét trin) til tabellen step_ingredient (et vilkårligt antal trin), til en database, der allerede er i brug. Samme
-- ændring står i database/schema.sql til nye databaser.
--
-- Tag en backup først (se README), og kør så:
-- Docker:  docker compose exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < database/migrations/2026-11-18-ingrediens-flere-trin.sql
-- pgAdmin: åbn filen i Query Tool på rrhub-databasen og tryk F5
--
-- Filen kan køres flere gange uden at gøre skade. Alle eksisterende koblinger kopieres til step_ingredient, før
-- kolonnen step_id fjernes, så ingen kobling går tabt. Alt sker i én transaktion, så en fejl ændrer ingenting.
--
-- Rækkefølge ved deploy: kør migrationen, og start derefter den nye app. Den gamle app bruger step_id, så i de
-- sekunder mellem migrationen og genstarten giver opskrifterne fejl (500). Den nye app starter ikke før migrationen
-- (ddl-auto=validate kræver step_ingredient). En side, der var åben før opdateringen, får "Siden er forældet" ved gem.
--
-- Tilbage til den gamle version: der er ingen automatisk vej tilbage, fordi step_id er fjernet. Gendan backuppen
-- fra før migrationen (README), eller skriv en omvendt migration, der tilføjer step_id igen og fylder den fra
-- step_ingredient (kun ét trin pr. ingrediens kan komme med; de øvrige koblinger går tabt).

BEGIN;

-- Hvilke trin en ingrediens bruges i. Slettes trinnet eller ingrediensen, forsvinder koblingen.
CREATE TABLE IF NOT EXISTS step_ingredient (
    step_id       INTEGER NOT NULL REFERENCES recipe_step(id) ON DELETE CASCADE,
    ingredient_id INTEGER NOT NULL REFERENCES recipe_ingredient(id) ON DELETE CASCADE,
    PRIMARY KEY (step_id, ingredient_id)
);
CREATE INDEX IF NOT EXISTS step_ingredient_ingredient_idx ON step_ingredient (ingredient_id);

DO $$
BEGIN
    -- Kun første gang: findes step_id stadig, kopieres koblingerne, og kolonnen fjernes
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = current_schema()
                 AND table_name = 'recipe_ingredient'
                 AND column_name = 'step_id') THEN
        INSERT INTO step_ingredient (step_id, ingredient_id)
        SELECT step_id, id FROM recipe_ingredient WHERE step_id IS NOT NULL
        ON CONFLICT DO NOTHING;

        ALTER TABLE recipe_ingredient DROP COLUMN step_id;
    END IF;
END
$$;

COMMIT;
