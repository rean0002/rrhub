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

## Login (Clerk)

Login klares af [Clerk](https://clerk.com). Opret en Clerk-app og sæt i `.env`:

- `CLERK_PUBLISHABLE_KEY`: den offentlige nøgle fra Clerk-dashboardet (API keys), `pk_test_...`. Adressen på Clerk-appen læses ud af nøglen, så der skal ikke stå andet.
- `CLERK_AUTHORIZED_PARTIES`: de adresser, appen bruges fra (kommasepareret). Lokalt `http://localhost:8082`.
- `HOUSEHOLD_MEMBERS`: husstandens medlemmer som `user_xxx:A,user_yyy:B` (Clerk-bruger-id og 1-3 bogstavers initialer). Bruger-id'et står under Users i Clerk-dashboardet.

Kun brugere på `HOUSEHOLD_MEMBERS` har adgang. Andre, der er logget ind i Clerk, får 403. Listen læses ved opstart, så genstart appen efter en ændring (`docker compose up -d`). En ugyldig liste stopper opstarten med en fejl, der siger hvilket medlem der er galt.

Sæt Clerk-appen til **Access mode = Invite-only** (Configure → User & authentication → Access mode i Clerk-dashboardet), så ingen selv kan oprette en konto, og invitér medlemmerne manuelt.

## Hvad der virker nu (trin 2)

- Appen og databasen starter med `docker compose up --build`.
- Login via Clerk på http://localhost:8082. Uden login sendes man til `/login.html`.
- Forsiden viser "Hej A – RRhub kommer snart" og en log ud-knap. En bruger, der ikke er på `HOUSEHOLD_MEMBERS`, ser "Din bruger har ikke adgang til denne husstand".
- Ved opstart lægges medlemmerne fra `HOUSEHOLD_MEMBERS` ind i tabellen `app_user` med deres initialer.
- `GET /api/health` og `GET /api/clerk-config` kræver ikke login. `GET /api/me` svarer med initialer, husstandens navn og standardantal personer (se `http/requests.http`). Resten af `/api` kræver login som medlem.
