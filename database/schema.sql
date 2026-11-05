-- =====================================================================
-- RRhub – databaseskema (PostgreSQL 16)
-- Køres automatisk af docker compose, første gang databasen er tom.
-- Filen kan køres igen uden fejl (IF NOT EXISTS / ON CONFLICT DO NOTHING).
-- Efter første deploy laves ændringer som scripts i database/migrations/.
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
-- Startdata: én husstand og de 7 Netto-afdelinger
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
    ('Kød & fisk',    3),
    ('Mejeri',        4),
    ('Kolonial',      5),
    ('Frost',         6),
    ('Husholdning',   7)
) AS d(name, sort_order)
ON CONFLICT (household_id, name) DO NOTHING;

-- Vand er en basisvare under Kolonial, så "Vand til at dække kødet" kan kobles uden at komme på listen
INSERT INTO item (household_id, name, department_id, unit, is_staple)
SELECT d.household_id, 'Vand', d.id, 'L', true
FROM department d
WHERE d.name = 'Kolonial'
  AND d.household_id = (SELECT id FROM household ORDER BY id LIMIT 1)
ON CONFLICT DO NOTHING;
