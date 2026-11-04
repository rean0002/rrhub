# RRhub

En lille app-hub til to personer, der deler en husstand. Hvert program er et modul i samme app med ét login. Det første modul er en madplan: opskrifter, ugeplan og indkøbsliste.

Bygget med Java 21, Spring Boot 3, PostgreSQL 16 og almindelig HTML/CSS/JavaScript. Planen for version 1 står i [docs/plan-v1.md](docs/plan-v1.md).

## Start lokalt

Kræver Docker. Maven og Java behøver ikke være installeret.

```
cp .env.example .env
docker compose up --build
```

Åbn http://localhost:8082. Databasen kører på port 5434 på din computer.

Skemaet i `database/schema.sql` (og de opdigtede testdata i `database/seed-dev.sql`) køres kun første gang, når databasen er tom. Vil du starte forfra med en tom database: `docker compose down -v`.

## Tests

```
docker run --rm -v "$PWD":/app -w /app maven:3.9-eclipse-temurin-21 mvn -q test
```

Testene kræver ingen database.

## Hvad der virker nu (trin 1)

- Appen og databasen starter med `docker compose up --build`.
- Databasen har tabellerne `household`, `app_user` og `department` med én husstand og 7 afdelinger. Hibernate tjekker ved opstart, at de passer til koden.
- `GET /api/health` svarer `{"status":"ok"}` (se `http/requests.http`). Resten af `/api` er låst, indtil login kommer i trin 2.
- Forsiden viser "RRhub – kommer snart".
