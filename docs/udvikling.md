# Udvikling: migrationer og databasetests

Supplement til "Start lokalt" og "Tests" i [README](../README.md).

## Ændringer i databasen (migrationer)

`database/schema.sql` har altid hele skemaet til en ny, tom database. En ændring af en tabel, der allerede findes, kommer også som en migration i `database/migrations/` med navnet `ÅÅÅÅ-MM-DD-navn.sql`. Migrationerne kan køres flere gange uden skade (`IF NOT EXISTS`) og kører i én transaktion. Hibernate tjekker ved opstart, at tabellerne passer (`ddl-auto=validate`), så appen starter ikke, før migrationen er kørt.

1. **Tag en backup** (mappen `backups/` er ikke i git):

   ```
   mkdir -p backups
   docker compose exec -T db sh -c 'pg_dump -Fc -U "$POSTGRES_USER" -d "$POSTGRES_DB"' > backups/rrhub-$(date +%F-%H%M).dump
   ls -l backups/
   ```

   Tjek, at filen ikke er tom. Den kan lægges tilbage med
   `docker compose exec -T db sh -c 'pg_restore --clean --if-exists -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < backups/<fil>.dump`.

2. **Kør migrationen** og byg appen igen:

   ```
   docker compose exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < database/migrations/2026-11-13-del-opskrift.sql
   docker compose up -d --build app
   ```

Kør altid alle migrationer, før `schema.sql` køres igen på en eksisterende database. Ellers fejler skemaet på et indeks til en kolonne, som kun migrationen tilføjer.

| Migration | Ændring |
|---|---|
| `2026-11-13-del-opskrift.sql` | `recipe_ingredient.component_recipe_id` til del-opskrifter (trin 6h) med CHECK-regler og indeks |
| `2026-11-19-tilpas-dag.sql` | Ny tabel `recipe_adjustment` til dagens tilpasning (trin 7e). Rører ingen eksisterende data |

Tilføjer en ændring kun en ny tabel (som `recipe_image` i trin 6d eller `shopping_list` i trin 9), kan `schema.sql` også køres igen, fordi den kun opretter det, der mangler:

```
docker compose exec -T db sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"' < database/schema.sql
docker compose up -d --build app
```

## Databasetests

Testene kræver ingen database. Undtagelsen er `ShoppingListDatabaseTest` (indkøbslisten og samtidige afkrydsninger mod en rigtig PostgreSQL) `RecipeComponentDatabaseTest` (del-opskrifter, databasens regler og samtidige PUT) og `DayAdjustmentDatabaseTest` (dagens tilpasning, trin 7e), som kun kører, når `RRHUB_TEST_DATABASE_URL` er sat. Den sletter data, så brug altid en midlertidig database og aldrig den fra `docker compose`:

```
docker network create rrhub-test
docker run -d --rm --name rrhub-test-db --network rrhub-test \
  -e POSTGRES_DB=rrhub_test -e POSTGRES_USER=rrhub_test -e POSTGRES_PASSWORD=rrhub_test \
  -v "$PWD/database/schema.sql":/docker-entrypoint-initdb.d/01-schema.sql:ro postgres:16
docker run --rm --network rrhub-test -e RRHUB_TEST_DATABASE_URL=jdbc:postgresql://rrhub-test-db:5432/rrhub_test \
  -v "$PWD":/app -w /app maven:3.9-eclipse-temurin-21 mvn -q test
docker stop rrhub-test-db && docker network rm rrhub-test
```
