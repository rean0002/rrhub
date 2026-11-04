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
