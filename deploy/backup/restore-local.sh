#!/usr/bin/env bash
# Gendanner en krypteret RRhub-backup i en midlertidig database på jeres Mac (trin 11b). Se docs/backup.md.
#
#   deploy/backup/restore-local.sh <backup.dump.age> <age-nøglefil> [--app]
#   deploy/backup/restore-local.sh --stop
#
# Databasen kører i compose-projektet "rrhub-restore" på 127.0.0.1:5435 (RESTORE_DB_PORT). Den lokale
# dev-database (rrhub-db-1) og produktionen røres aldrig. Det dekrypterede dump skrives aldrig til disken.
# --app starter også appen mod kopien på http://localhost:8083 (RESTORE_APP_PORT) med Clerk-værdierne fra .env.
# --stop sletter kopien igen (containere, volume og det byggede image).
#
# Virker med macOS' egen bash 3.2. Kræver Docker og age (brew install age).
set -euo pipefail
umask 077

script_dir="$(cd "$(dirname "$0")" && pwd)"
repo_dir="$(cd "$script_dir/../.." && pwd)"
compose_file="$script_dir/docker-compose.restore.yml"
export RESTORE_DB_PORT="${RESTORE_DB_PORT:-5435}"
export RESTORE_APP_PORT="${RESTORE_APP_PORT:-8083}"

fail() { echo "FEJL: $*" >&2; exit 1; }
usage() {
    echo "Brug: $0 <backup.dump.age> <age-nøglefil> [--app]" >&2
    echo "      $0 --stop" >&2
    exit 2
}

# Altid samme projektnavn og fil, så kun den midlertidige kopi kan rammes
restore_compose() {
    docker compose -p rrhub-restore -f "$compose_file" "$@"
}

command -v docker > /dev/null || fail "Docker er ikke installeret"

# Kun mod Docker på denne Mac. Peger Docker på en anden maskine (fx serveren), stopper scriptet, så backuppen
# aldrig dekrypteres og sendes derhen.
docker_host="${DOCKER_HOST:-}"
if [[ -z "$docker_host" ]]; then
    docker_host="$(docker context inspect --format '{{.Endpoints.docker.Host}}' 2> /dev/null)" \
        || fail "kunne ikke læse Docker-context ($(docker context show 2> /dev/null))"
fi
[[ "$docker_host" == unix://* ]] \
    || fail "Docker peger ikke på denne Mac ($docker_host). Skift med: docker context use desktop-linux, og fjern DOCKER_HOST"

if [[ "${1:-}" == "--stop" ]]; then
    [[ $# -eq 1 ]] || usage
    restore_compose --profile app down --volumes --rmi local
    echo "Den midlertidige kopi er slettet."
    exit 0
fi

[[ $# -eq 2 || $# -eq 3 ]] || usage
backup_file="$1"
identity_file="$2"
start_app=false
if [[ $# -eq 3 ]]; then
    [[ "$3" == "--app" ]] || usage
    start_app=true
fi

command -v age > /dev/null || fail "age er ikke installeret (brew install age)"
[[ -f "$backup_file" ]] || fail "backupfilen $backup_file findes ikke"
[[ -f "$identity_file" ]] || fail "nøglefilen $identity_file findes ikke"

if [[ -n "$(restore_compose ps -a -q db)" ]]; then
    fail "der findes allerede en midlertidig kopi. Slet den først med: $0 --stop"
fi

# Tjek nøglen, før der startes noget. age dekrypterer til /dev/null, så intet skrives til disken.
echo "Tjekker, at nøglen kan dekryptere $backup_file ..."
age -d -i "$identity_file" "$backup_file" > /dev/null \
    || fail "kunne ikke dekryptere. Er det den rigtige nøglefil, og er filen hel?"

echo "Starter en midlertidig database (rrhub-restore, port $RESTORE_DB_PORT) ..."
restore_compose up -d --wait db

echo "Gendanner ..."
# Databasen er ny og tom, så der skal ikke --clean til. --single-transaction: alt eller intet.
if ! age -d -i "$identity_file" "$backup_file" \
    | restore_compose exec -T db pg_restore --no-owner --no-privileges --exit-on-error --single-transaction \
        -U rrhub -d rrhub; then
    fail "gendannelsen mislykkedes. Den midlertidige database kører stadig, så fejlen kan undersøges. Slet den med: $0 --stop"
fi

echo
echo "Gendannet. Indhold:"
restore_compose exec -T db psql -U rrhub -d rrhub -v ON_ERROR_STOP=1 -P footer=off <<'SQL'
SELECT (SELECT count(*) FROM recipe)            AS opskrifter,
       (SELECT count(*) FROM recipe_image)      AS billeder,
       (SELECT count(*) FROM plan_meal)         AS planlagte_dage,
       (SELECT count(*) FROM shopping_list_line) AS indkoebslinjer,
       (SELECT max(updated_at) FROM recipe)     AS senest_rettede_opskrift;
SELECT r.id, r.name AS opskrift, octet_length(i.data) AS bytes, md5(i.data) AS md5
FROM recipe_image i JOIN recipe r ON r.id = i.recipe_id
ORDER BY i.uploaded_at DESC
LIMIT 5;
SQL

if [[ "$start_app" == true ]]; then
    env_args=()
    if [[ -f "$repo_dir/.env" ]]; then
        env_args=(--env-file "$repo_dir/.env")
    else
        echo "Advarsel: $repo_dir/.env findes ikke, så appen får ingen Clerk-nøgle, og ingen kan logge ind." >&2
    fi
    echo
    echo "Bygger og starter appen mod kopien (det tager et par minutter første gang) ..."
    # ${env_args[@]+...} undgår fejlen "unbound variable" i bash 3.2, når listen er tom
    restore_compose ${env_args[@]+"${env_args[@]}"} --profile app up -d --build --wait app
    echo
    echo "Åbn http://localhost:$RESTORE_APP_PORT, log ind og åbn en opskrift med billede"
    echo "(fx http://localhost:$RESTORE_APP_PORT/opskrift.html?id=<id fra listen ovenfor>)."
fi

echo
echo "Når I er færdige: $0 --stop"
