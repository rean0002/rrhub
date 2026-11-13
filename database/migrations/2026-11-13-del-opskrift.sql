-- Del-opskrifter (trin 6h): en ingrediens kan være en anden opskrift ("1 portion guacamole"), til en database,
-- der allerede er i brug. Samme ændring står i database/schema.sql til nye databaser.
--
-- Tag en backup først (se README), og kør så:
-- Docker:  docker compose exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < database/migrations/2026-11-13-del-opskrift.sql
-- pgAdmin: åbn filen i Query Tool på rrhub-databasen og tryk F5
--
-- Filen kan køres flere gange uden at gøre skade. Den rører ingen eksisterende rækker: alle får
-- component_recipe_id NULL, og det opfylder de nye regler. Alt sker i én transaktion, så en fejl ændrer ingenting.

BEGIN;

-- Linjen er en del-opskrift. amount er antal gange (1, 0,5, 2), unit er NULL og unit_label 'portion'.
-- RESTRICT: en del-opskrift, der er i brug, kan ikke slettes (RecipeService giver 409, før databasen gør).
ALTER TABLE recipe_ingredient
    ADD COLUMN IF NOT EXISTS component_recipe_id INTEGER NULL REFERENCES recipe(id) ON DELETE RESTRICT;

DO $$
BEGIN
    -- En del-opskrift har antal gange og ingen vare, enhed eller interval
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'recipe_ingredient_component_check'
                     AND conrelid = 'recipe_ingredient'::regclass) THEN
        ALTER TABLE recipe_ingredient ADD CONSTRAINT recipe_ingredient_component_check
            CHECK (component_recipe_id IS NULL
                OR (item_id IS NULL AND unit IS NULL AND amount IS NOT NULL AND amount_min IS NULL));
    END IF;

    -- En opskrift kan ikke bruge sig selv
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conname = 'recipe_ingredient_component_self_check'
                     AND conrelid = 'recipe_ingredient'::regclass) THEN
        ALTER TABLE recipe_ingredient ADD CONSTRAINT recipe_ingredient_component_self_check
            CHECK (component_recipe_id <> recipe_id);
    END IF;
END
$$;

-- Samme del-opskrift højst én gang pr. ret, og opslag "hvilke retter bruger guacamole?" (sletning, 409)
CREATE UNIQUE INDEX IF NOT EXISTS recipe_ingredient_component_uq ON recipe_ingredient (recipe_id, component_recipe_id)
    WHERE component_recipe_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS recipe_ingredient_component_idx ON recipe_ingredient (component_recipe_id);

COMMIT;
