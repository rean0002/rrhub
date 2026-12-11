# CLAUDE.md

RRhub: an app hub for a two-person household, with modules behind one login. First module: meal planner (recipes, weekly plan, shopping list, v2 budget). **Read `BRIEF.md` first** (problem, users, features per version, decisions).

Status: building v1 one step at a time from the build plan in `docs/plan-v1.md` (also the data model); `docs/udviklingslog.md` lists what each finished step added (newest first); README keeps only a short feature list for visitors, so update it only when a step adds a feature worth listing. Migrations and database tests are in `docs/udvikling.md`. Mobile mockups are in `design/`.

## Stack (decided)

- Java 21, Spring Boot 3 (Web, Data JPA, Bean Validation, Security); PostgreSQL 16.
- `database/schema.sql` with `ddl-auto=validate`; changes to an existing DB as idempotent `database/migrations/YYYY-MM-DD-name.sql`.
- Plain HTML/CSS/JS from `src/main/resources/static`, no framework or build step; a PWA (manifest + service worker) for the phone's home screen.
- Clerk login (JWT checked via JWKS), one user each. Docker Compose locally (app, db, test mail server if mail is added).
- Hosting: small VPS with Docker Compose, Caddy for HTTPS, nightly encrypted `pg_dump` stored off the server.
- Same setup as the developer's billetsystem project (path in the uncommitted `CLAUDE.local.md`): reuse its Clerk, Compose, schema/migration and test patterns before inventing new ones.

## Rules

- **Keep v1 small:** one developer, limited time. Suggest v2/v3 features instead of building them.
- **Mobile first:** every screen works at 360px with large touch targets, and on a computer.
- **Money** in integer øre. Quantities always have a unit; convert only where needed (dl ↔ l, g ↔ kg, stk).
- **Household data:** both users see and edit the same recipes, plans and lists; everything except the PWA shell requires login.
- **Shared list:** polling every few seconds, no WebSockets in v1; two people ticking at once must not lose changes.
- **Secrets** (DB password, Clerk keys) only in git-ignored `.env`; made-up keys in tests.
- **Public repo:** no real names, real recipes or personal data in code, seed data or commits.
- Unit-test business logic: ingredient parsing, shopping-list sums, price/budget math.

## Conventions

- Danish UI text, README and commits (short imperative sentence); English identifiers.
- Packages per module: `controller`, `service`, `repository`, `model`, `dto`; plus `core.security`, `core.exception`, `madplan.parse`.
- Design: simple, calm, distinctive through color, type and spacing; no decorative gimmicks.
- Shopping list sorted by Netto department (adjustable): Frugt & grønt, Brød, Køl, Kød & fisk, Mejeri, Kolonial, Konserves, Krydderier, Frost, Husholdning.
