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

-- To opdigtede, generiske opskrifter med grupper, interval, pakkeord, ukendte varer og koblinger til trin.
-- Springes over, hvis husstanden allerede har opskrifter.
DO $$
DECLARE
    h  INTEGER;
    r  INTEGER;
    s0 INTEGER;
    s1 INTEGER;
    s2 INTEGER;
BEGIN
    SELECT id INTO h FROM household ORDER BY id LIMIT 1;
    IF h IS NULL OR EXISTS (SELECT 1 FROM recipe WHERE household_id = h) THEN
        RETURN;
    END IF;

    -- 1) Pasta med kødsauce: to grupper, interval, "fed", dåse (PK) og én ukendt vare (parmesan)
    INSERT INTO recipe (household_id, name, servings, notes)
    VALUES (h, 'Pasta med kødsauce', 4, 'Saucen kan fryses i op til tre måneder.')
    RETURNING id INTO r;
    INSERT INTO recipe_step (recipe_id, position, text)
    VALUES (r, 0, 'Hak løget og hvidløget fint, og riv gulerødderne.') RETURNING id INTO s0;
    INSERT INTO recipe_step (recipe_id, position, text)
    VALUES (r, 1, 'Brun oksekødet i en gryde, og kom grøntsagerne, tomaterne og fløden i. Lad saucen simre i 20 minutter.')
    RETURNING id INTO s1;
    INSERT INTO recipe_step (recipe_id, position, text)
    VALUES (r, 2, 'Kog pastaen i vand med salt, og server den med saucen og revet parmesan.') RETURNING id INTO s2;
    INSERT INTO recipe_ingredient
        (recipe_id, position, group_name, raw_text, name, item_id, amount_min, amount, unit, unit_label, note)
    VALUES
        (r, 0, 'Sauce',   '1 løg',                  'løg',             (SELECT id FROM item WHERE household_id = h AND name = 'Løg'),             NULL, 1,   'STK', NULL,   NULL),
        (r, 1, 'Sauce',   '2 fed hvidløg',          'hvidløg',         (SELECT id FROM item WHERE household_id = h AND name = 'Hvidløg'),         NULL, 2,   NULL,  'fed',  NULL),
        (r, 2, 'Sauce',   '2-3 gulerødder',         'gulerødder',      (SELECT id FROM item WHERE household_id = h AND name = 'Gulerødder'),      2,    3,   'STK', NULL,   NULL),
        (r, 3, 'Sauce',   '400 g hakket oksekød',   'hakket oksekød',  (SELECT id FROM item WHERE household_id = h AND name = 'Hakket oksekød'),  NULL, 400, 'G',   NULL,   NULL),
        (r, 4, 'Sauce',   '1 dåse hakkede tomater', 'hakkede tomater', (SELECT id FROM item WHERE household_id = h AND name = 'Hakkede tomater'), NULL, 1,   'PK',  'dåse', NULL),
        (r, 5, 'Sauce',   '1 dl fløde',             'fløde',           (SELECT id FROM item WHERE household_id = h AND name = 'Piskefløde'),      NULL, 1,   'DL',  NULL,   NULL),
        (r, 6, 'Desuden', '400 g pasta',            'pasta',           (SELECT id FROM item WHERE household_id = h AND name = 'Pasta'),           NULL, 400, 'G',   NULL,   NULL),
        (r, 7, 'Desuden', 'salt',                   'salt',            (SELECT id FROM item WHERE household_id = h AND name = 'Salt'),            NULL, NULL, NULL, NULL,   NULL),
        (r, 8, 'Desuden', 'parmesan, revet',        'parmesan',        NULL,                                                                      NULL, NULL, NULL, NULL,   'revet');
    -- Trinkoblingerne (step_ingredient): ingrediensens position og trinnet. Løg, hvidløg og gulerødder hakkes i
    -- trin 1 og kommes i gryden i trin 2 (samme ingrediens ved to trin)
    INSERT INTO step_ingredient (step_id, ingredient_id)
    SELECT v.step_id, i.id
    FROM (VALUES (0, s0), (1, s0), (2, s0), (0, s1), (1, s1), (2, s1), (3, s1), (4, s1), (5, s1), (6, s2), (7, s2), (8, s2)) AS v(position, step_id)
    JOIN recipe_ingredient i ON i.recipe_id = r AND i.position = v.position;

    -- 2) Kylling i fad: favorit med kilde, gruppen "Til formen", interval og et ukendt bundt (PK + label)
    INSERT INTO recipe (household_id, name, servings, source_url, is_favorite)
    VALUES (h, 'Kylling i fad med grøntsager', 2, 'https://example.com/opskrift', true)
    RETURNING id INTO r;
    INSERT INTO recipe_step (recipe_id, position, text)
    VALUES (r, 0, 'Smør et ovnfast fad, og tænd ovnen på 200 °C.') RETURNING id INTO s0;
    INSERT INTO recipe_step (recipe_id, position, text)
    VALUES (r, 1, 'Skær kyllingebrystet, gulerødderne og løget i stykker, og vend det hele med olivenolie og salt i fadet.')
    RETURNING id INTO s1;
    INSERT INTO recipe_step (recipe_id, position, text)
    VALUES (r, 2, 'Bag i 30 minutter. Kom ærterne og persillen i de sidste 5 minutter.') RETURNING id INTO s2;
    INSERT INTO recipe_ingredient
        (recipe_id, position, group_name, raw_text, name, item_id, amount_min, amount, unit, unit_label, note)
    VALUES
        (r, 0, NULL,         '300 g kyllingebryst', 'kyllingebryst', (SELECT id FROM item WHERE household_id = h AND name = 'Kyllingebryst'), NULL, 300, 'G',    NULL,    NULL),
        (r, 1, NULL,         '3-4 gulerødder',      'gulerødder',    (SELECT id FROM item WHERE household_id = h AND name = 'Gulerødder'),    3,    4,   'STK',  NULL,    NULL),
        (r, 2, NULL,         '1 løg',               'løg',           (SELECT id FROM item WHERE household_id = h AND name = 'Løg'),           NULL, 1,   'STK',  NULL,    NULL),
        (r, 3, NULL,         '2 spsk olivenolie',   'olivenolie',    (SELECT id FROM item WHERE household_id = h AND name = 'Olivenolie'),    NULL, 2,   'SPSK', NULL,    NULL),
        (r, 4, NULL,         'salt',                'salt',          (SELECT id FROM item WHERE household_id = h AND name = 'Salt'),          NULL, NULL, NULL,  NULL,    NULL),
        (r, 5, NULL,         '150 g ærter',         'ærter',         (SELECT id FROM item WHERE household_id = h AND name = 'Ærter'),         NULL, 150, 'G',    NULL,    NULL),
        (r, 6, NULL,         '1 bundt persille',    'persille',      NULL,                                                                    NULL, 1,   'PK',   'bundt', NULL),
        (r, 7, 'Til formen', 'smør',                'smør',          (SELECT id FROM item WHERE household_id = h AND name = 'Smør'),          NULL, NULL, NULL,  NULL,    NULL);
    -- Trinkoblingerne (step_ingredient): ingrediensens position og trinnet
    INSERT INTO step_ingredient (step_id, ingredient_id)
    SELECT v.step_id, i.id
    FROM (VALUES (0, s1), (1, s1), (2, s1), (3, s1), (4, s1), (5, s2), (6, s2), (7, s0)) AS v(position, step_id)
    JOIN recipe_ingredient i ON i.recipe_id = r AND i.position = v.position;
END $$;
