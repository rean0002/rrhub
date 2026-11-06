# CLAUDE.md

RRhub is a personal app hub for two users who share a household. Each program is a module inside one app with one login. The first module is a meal planner: recipes, weekly plan, shopping list and (v2) budget. **Read `BRIEF.md` first**: it has the problem, users, features per version and the decisions made so far.

Status: building version 1, one step at a time (see the build plan in `docs/plan-v1.md`; README's "Hvad der virker nu" says which steps are done). The data model and step-by-step build plan for version 1 are in `docs/plan-v1.md`; mobile mockups of the weekly plan, recipe and shopping list are in `design/`. Build one step of the plan at a time.

## Stack (decided)

- Java 21, Spring Boot 3, Spring Web, Spring Data JPA, Bean Validation, Spring Security.
- PostgreSQL 16. Schema in `database/schema.sql` with `ddl-auto=validate`, and changes to an existing database as idempotent scripts in `database/migrations/YYYY-MM-DD-name.sql`.
- Frontend: plain HTML/CSS/JS served by Spring Boot from `src/main/resources/static`, no framework or build step. A PWA (web app manifest + service worker) so it can be installed on a phone's home screen.
- Login: Clerk (JWT checked on the server via JWKS), one user each.
- Docker Compose for local development (app, db, and a test mail server if mail is added).
- Hosted on the internet with HTTPS and database backups on a small VPS: Docker Compose, Caddy for automatic HTTPS, nightly encrypted `pg_dump` backups stored off the server.

Same setup and conventions as the developer's earlier billetsystem project (its local path is in `CLAUDE.local.md`, which is not committed). Look there for working examples of Clerk, Docker Compose, schema/migrations and tests before inventing something new.

## Rules

- **Keep version 1 small.** One developer builds it alone and it must not take too long. Do not add v2/v3 features early; suggest them instead.
- **Mobile first.** Every screen must work well on a phone (360px wide, large touch targets) and also on a computer.
- **Money** is stored as integer øre. Quantities need a unit; convert between units only where it is needed (dl ↔ l, g ↔ kg, stk).
- **Data belongs to the household.** Both users see and edit the same recipes, plans and lists. Everything except the PWA shell requires login.
- **Shared list:** the shopping list refreshes by polling (a few seconds); no WebSockets in v1. Handle two people ticking at the same time without losing changes.
- **Secrets** (DB password, Clerk keys) only in `.env` (git-ignored). Never commit real keys; use made-up keys in tests.
- **Privacy:** the repo is public. Keep real names, real recipes and personal data out of code, seed data and commits.
- Write unit tests for business logic (ingredient parsing, summing the shopping list, price/budget calculation).

## Conventions

- UI text, README and commit messages in Danish. Code identifiers in English.
- Commit messages: short imperative Danish sentence.
- Packages: per module `controller`, `service`, `repository`, `model`, `dto`; plus `core.security`, `core.exception`, `madplan.parse`.
- Design: simple, calm and distinctive through color, typography and spacing. No decorative gimmicks.
- The shopping list is sorted by Netto department: Frugt & grønt, Brød, Kød & fisk, Mejeri, Kolonial, Frost, Husholdning (order adjustable).
