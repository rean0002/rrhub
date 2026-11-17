-- Skifter husstandens Clerk-bruger-id'er fra udviklingsinstansen til produktionsinstansen (se docs/deploy.md).
--
-- Clerk-id'et står kun ét sted: app_user.clerk_user_id. Alt andet (fx recipe_image.uploaded_by og
-- shopping_list_line.updated_by) peger på app_user.id, som ikke ændres. Så det er nok at rette app_user.
--
-- Kør med de rigtige id'er som psql-variablen map (gammelt:nyt, kommasepareret), fx:
--   docker compose -f docker-compose.prod.yml --env-file .env.prod exec -T db \
--     sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v map="$0"' \
--     'user_gammeltA:user_nytA,user_gammeltB:user_nytB' < deploy/remap-clerk-ids.sql
--
-- Kan køres flere gange: står det nye id der allerede (og det gamle findes ikke), sker der ingenting. Har appen nået
-- at starte med de nye id'er og oprettet nye medlemmer efter restore, flyttes deres henvisninger over på det gamle
-- medlem, og de nye rækker slettes. Kun rækker med et højere id end det gamle medlem, der er oprettet efter den nyeste
-- opskrift (altså af appen efter restore), flettes. Ellers stopper scriptet.
-- Scriptet stopper uden at ændre noget (alt sker i én transaktion), hvis map har forkert form, et id står to gange,
-- et nyt id også står som gammelt id, hverken det gamle eller det nye id findes, eller det nye id står på en række,
-- der ser ud til at komme fra dumpet. Det kan ikke opdage to id'er, der er byttet om mellem to nye medlemmer.

\if :{?map}
\else
    \echo 'Mangler -v map=user_gammeltA:user_nytA,user_gammeltB:user_nytB'
    \set map ''
\endif

BEGIN;

CREATE TEMP TABLE clerk_id_map (old_id TEXT NOT NULL, new_id TEXT NOT NULL) ON COMMIT DROP;

INSERT INTO clerk_id_map (old_id, new_id)
SELECT trim(split_part(pair, ':', 1)), trim(split_part(pair, ':', 2))
FROM unnest(string_to_array(:'map', ',')) AS pair
WHERE trim(pair) <> '';

DO $$
DECLARE
    m          RECORD;
    old_user   INTEGER;
    new_user   INTEGER;
    fk         RECORD;
    moved      INTEGER;
BEGIN
    IF NOT EXISTS (SELECT 1 FROM clerk_id_map) THEN
        RAISE EXCEPTION 'map er tom';
    END IF;
    IF EXISTS (SELECT 1 FROM clerk_id_map
               WHERE old_id !~ '^user_[A-Za-z0-9]{1,59}$' OR new_id !~ '^user_[A-Za-z0-9]{1,59}$') THEN
        RAISE EXCEPTION 'map skal have formen user_gammelt:user_nyt, kommasepareret';
    END IF;
    IF EXISTS (SELECT 1 FROM clerk_id_map WHERE old_id = new_id)
       OR (SELECT count(DISTINCT old_id) FROM clerk_id_map) <> (SELECT count(*) FROM clerk_id_map)
       OR (SELECT count(DISTINCT new_id) FROM clerk_id_map) <> (SELECT count(*) FROM clerk_id_map)
       OR EXISTS (SELECT 1 FROM clerk_id_map a JOIN clerk_id_map b ON a.old_id = b.new_id) THEN
        RAISE EXCEPTION 'map har et id to gange, eller et gammelt id er også et nyt id';
    END IF;

    FOR m IN SELECT * FROM clerk_id_map LOOP
        SELECT id INTO old_user FROM app_user WHERE clerk_user_id = m.old_id;
        SELECT id INTO new_user FROM app_user WHERE clerk_user_id = m.new_id;

        IF old_user IS NULL AND new_user IS NULL THEN
            RAISE EXCEPTION 'Hverken % eller % findes i app_user. Tastefejl?', m.old_id, m.new_id;
        ELSIF old_user IS NULL THEN
            RAISE NOTICE 'app_user.id % har allerede det nye id (intet at gøre)', new_user;
            CONTINUE;
        END IF;

        -- En række med det nye id flettes kun, hvis appen har oprettet den efter restore: den har et højere id end det
        -- gamle medlem og er oprettet efter den nyeste opskrift. Ellers kom den fra dumpet og er et rigtigt medlem (fx en
        -- fejl, hvor et andet medlems gamle id står som nyt id), og den må ikke flettes og slettes.
        IF new_user IS NOT NULL AND (
               new_user <= old_user
            OR (SELECT created_at FROM app_user WHERE id = new_user)
               <= coalesce((SELECT max(created_at) FROM recipe), '-infinity'::timestamptz)) THEN
            RAISE EXCEPTION 'Det nye id % står allerede på app_user.id %, som ser ud til at komme fra dumpet og ikke fra '
                'appen (lavere id end app_user.id % eller oprettet før den nyeste opskrift). Tjek map. Intet er ændret.',
                m.new_id, new_user, old_user;
        END IF;

        IF new_user IS NOT NULL THEN
            -- Appen har oprettet et nyt medlem med det nye id (efter restore, så det har et højere id). Flyt alle henvisninger til app_user (fundet via
            -- fremmednøglerne, så nye tabeller også kommer med) over på det gamle medlem, og slet det nye.
            FOR fk IN
                SELECT c.conrelid::regclass AS tbl, a.attname AS col
                FROM pg_constraint c
                JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1]
                WHERE c.contype = 'f' AND c.confrelid = 'app_user'::regclass AND array_length(c.conkey, 1) = 1
            LOOP
                EXECUTE format('UPDATE %s SET %I = $1 WHERE %I = $2', fk.tbl, fk.col, fk.col)
                    USING old_user, new_user;
                GET DIAGNOSTICS moved = ROW_COUNT;
                IF moved > 0 THEN
                    RAISE NOTICE '% række(r) i %.% flyttet fra app_user.id % til %', moved, fk.tbl, fk.col, new_user, old_user;
                END IF;
            END LOOP;
            DELETE FROM app_user WHERE id = new_user;
            RAISE NOTICE 'app_user.id % (oprettet af appen med det nye id) er slettet', new_user;
        END IF;

        UPDATE app_user SET clerk_user_id = m.new_id WHERE id = old_user;
        RAISE NOTICE 'app_user.id % har nu det nye id', old_user;
    END LOOP;

    -- Medlemmer, der ikke står som nyt id i map, kan ikke logge ind med produktionsinstansen (fx et medlem, der
    -- mangler i map, eller testbrugere fra udvikling). De slettes ikke, fordi data kan pege på dem.
    FOR m IN SELECT u.id, u.initials, u.clerk_user_id FROM app_user u
             WHERE u.clerk_user_id NOT IN (SELECT new_id FROM clerk_id_map) ORDER BY u.id LOOP
        RAISE WARNING 'app_user.id % (%) har et id, der ikke er et nyt id i map: %', m.id, m.initials, m.clerk_user_id;
    END LOOP;
END
$$;

COMMIT;

-- Til kontrol: husstandens medlemmer. Initialerne opdateres fra HOUSEHOLD_MEMBERS, når appen starter.
SELECT id, initials, clerk_user_id FROM app_user ORDER BY id;
