-- Flere afdelinger: Køl, Konserves og Krydderier, til en database, der allerede er i brug. Samme startdata står
-- i database/schema.sql til nye databaser.
--
-- Tag en backup først (se README), og kør så:
-- Docker:  docker compose exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < database/migrations/2026-11-18-flere-afdelinger.sql
-- pgAdmin: åbn filen i Query Tool på rrhub-databasen og tryk F5
--
-- Filen kan køres flere gange uden at gøre skade. Den flytter ingen varer: de bliver i deres afdeling, til de
-- flyttes i varekataloget. Afdelingernes rækkefølge sættes til butikkens nye rækkefølge (den kan ikke ændres i
-- appen endnu). Alt sker i én transaktion, så en fejl ændrer ingenting.

BEGIN;

INSERT INTO department (household_id, name, sort_order)
SELECT h.id, d.name, d.sort_order
FROM household h
CROSS JOIN (VALUES
    ('Køl',         3),
    ('Konserves',   7),
    ('Krydderier',  8)
) AS d(name, sort_order)
ON CONFLICT (household_id, name) DO NOTHING;

UPDATE department d
SET sort_order = o.sort_order
FROM (VALUES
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
) AS o(name, sort_order)
WHERE d.name = o.name
  AND d.sort_order <> o.sort_order;

COMMIT;
