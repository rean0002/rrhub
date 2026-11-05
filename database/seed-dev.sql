-- =====================================================================
-- RRhub – opdigtede testdata, kun til lokal udvikling (aldrig i drift).
-- Køres af docker compose efter schema.sql, første gang databasen er tom.
-- Ingen rigtige navne, opskrifter eller persondata her.
-- =====================================================================

-- Almindelige varer fordelt på afdelingerne, så varekataloget ikke er tomt lokalt
INSERT INTO item (household_id, name, department_id, unit, package_size, package_label, is_staple)
SELECT d.household_id, v.name, d.id, v.unit, v.package_size, v.package_label, v.is_staple
FROM (VALUES
    ('Løg',             'Frugt & grønt', 'KG',  1.000,   'net',   false),
    ('Gulerødder',      'Frugt & grønt', 'KG',  1.000,   'pose',  false),
    ('Hvidløg',         'Frugt & grønt', 'STK', 3.000,   'net',   false),
    ('Rugbrød',         'Brød',          'G',   1000.000, NULL,   false),
    ('Kyllingebryst',   'Kød & fisk',    'G',   500.000, 'bakke', false),
    ('Hakket oksekød',  'Kød & fisk',    'G',   400.000, 'bakke', false),
    ('Piskefløde',      'Mejeri',        'DL',  2.500,   NULL,    false),
    ('Smør',            'Mejeri',        'G',   250.000, NULL,    false),
    ('Hakkede tomater', 'Kolonial',      'PK',  1.000,   'dåse',  false),
    ('Pasta',           'Kolonial',      'G',   500.000, 'pose',  false),
    ('Salt',            'Kolonial',      'G',   1000.000, NULL,   true),
    ('Olivenolie',      'Kolonial',      'L',   1.000,   'flaske', true),
    ('Ærter',           'Frost',         'G',   450.000, 'pose',  false)
) AS v(name, department, unit, package_size, package_label, is_staple)
JOIN department d ON d.name = v.department
               AND d.household_id = (SELECT id FROM household ORDER BY id LIMIT 1)
ON CONFLICT DO NOTHING;

INSERT INTO item_alias (household_id, alias, item_id)
SELECT i.household_id, a.alias, i.id
FROM (VALUES
    ('fløde',         'Piskefløde'),
    ('hakket kød',    'Hakket oksekød'),
    ('dåsetomater',   'Hakkede tomater')
) AS a(alias, item_name)
JOIN item i ON i.name = a.item_name
ON CONFLICT DO NOTHING;
