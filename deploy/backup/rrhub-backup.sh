#!/usr/bin/env bash
# Natlig backup af RRhub (trin 11b). Se docs/backup.md.
#
# pg_dump -Fc i db-containeren -> krypteres med age til en offentlig nøgle -> gemmes lokalt -> uploades med rclone.
# Det ukrypterede dump rører aldrig disken: det går direkte fra pg_dump til age i et pipe.
# Den private nøgle findes ikke på serveren, så serveren kan skrive backups, men ikke læse dem.
#
# Køres af rrhub-backup.service (som root). Al output går til journald: journalctl -u rrhub-backup
# Exit-kode 0 betyder, at backuppen er gemt lokalt OG uploadet. Alt andet giver en exit-kode over 0.
#
# Konfiguration: /etc/rrhub-backup/backup.env (se rrhub-backup.env.example). En anden fil kan vælges med
# RRHUB_BACKUP_CONFIG=/sti/til/fil (bruges i test).
set -euo pipefail
umask 077

CONFIG_FILE="${RRHUB_BACKUP_CONFIG:-/etc/rrhub-backup/backup.env}"

log() { echo "rrhub-backup: $*"; }
fail() { echo "rrhub-backup: FEJL: $*" >&2; exit 1; }

[[ -r "$CONFIG_FILE" ]] || fail "kan ikke læse $CONFIG_FILE"
# shellcheck source=rrhub-backup.env.example
source "$CONFIG_FILE"

: "${AGE_RECIPIENT:?Sæt AGE_RECIPIENT (age1...) i $CONFIG_FILE}"
: "${RCLONE_DEST:?Sæt RCLONE_DEST (fx rrhub-b2:bucket/rrhub) i $CONFIG_FILE}"
DB_CONTAINER="${DB_CONTAINER:-rrhub-prod-db-1}"
LOCAL_DIR="${LOCAL_DIR:-/var/backups/rrhub}"
KEEP_LOCAL="${KEEP_LOCAL:-3}"
MIN_BYTES="${MIN_BYTES:-20000}"
SHRINK_LIMIT_PERCENT="${SHRINK_LIMIT_PERCENT:-50}"
RCLONE_CONFIG_FILE="${RCLONE_CONFIG_FILE:-/etc/rrhub-backup/rclone.conf}"
HEALTHCHECK_URL="${HEALTHCHECK_URL:-}"

[[ "$KEEP_LOCAL" =~ ^[1-9][0-9]*$ ]] || fail "KEEP_LOCAL skal være et heltal over 0"
[[ "$MIN_BYTES" =~ ^[0-9]+$ ]] || fail "MIN_BYTES skal være et heltal"
[[ "$SHRINK_LIMIT_PERCENT" =~ ^[0-9]+$ ]] || fail "SHRINK_LIMIT_PERCENT skal være et heltal"

# Én eller flere offentlige nøgler adskilt af mellemrum (fx en ekstra nøgle, der ligger et andet sted)
age_args=()
for recipient in $AGE_RECIPIENT; do
    [[ "$recipient" =~ ^age1[0-9a-z]+$ ]] || fail "AGE_RECIPIENT skal være offentlige age-nøgler (age1...), ikke den private nøgle"
    age_args+=(-r "$recipient")
done

# Ping til fx healthchecks.io, kun hvis HEALTHCHECK_URL er sat. Et ping, der fejler, stopper ikke backuppen.
# Adressen sendes til curl via stdin (-K -), ikke som argument, så den ikke kan ses i ps af andre brugere.
ping_healthcheck() {
    [[ -n "$HEALTHCHECK_URL" ]] || return 0
    printf 'url = "%s"\n' "${HEALTHCHECK_URL%/}$1" \
        | curl -fsS -m 10 --retry 3 -o /dev/null -K - || log "advarsel: kunne ikke pinge healthcheck"
}

partial=""
on_exit() {
    local status=$?
    if [[ -n "$partial" && -e "$partial" ]]; then
        rm -f -- "$partial"
    fi
    if [[ $status -ne 0 ]]; then
        echo "rrhub-backup: backuppen mislykkedes (exit $status)" >&2
    fi
    ping_healthcheck "/$status"
    exit "$status"
}
trap on_exit EXIT

for cmd in docker age rclone; do
    command -v "$cmd" > /dev/null || fail "$cmd er ikke installeret"
done
[[ -r "$RCLONE_CONFIG_FILE" ]] || fail "kan ikke læse rclone-konfigurationen $RCLONE_CONFIG_FILE"

ping_healthcheck "/start"

mkdir -p -- "$LOCAL_DIR"
chmod 700 -- "$LOCAL_DIR"
# Rester fra en kørsel, der blev afbrudt hårdt (fx strømsvigt), hvor trap ikke nåede at rydde op
find "$LOCAL_DIR" -maxdepth 1 -type f -name '.rrhub-*.partial' -delete

name="rrhub-$(date -u +%Y-%m-%dT%H%MZ).dump.age"
final="$LOCAL_DIR/$name"
[[ ! -e "$final" ]] || fail "$final findes allerede (to kørsler samme minut?)"
partial="$LOCAL_DIR/.$name.partial"

# Størrelsen på den forrige backup, til tjekket til sidst
previous_size=""
previous="$(find "$LOCAL_DIR" -maxdepth 1 -type f -name 'rrhub-*.dump.age' | sort | tail -n 1)"
if [[ -n "$previous" ]]; then
    previous_size="$(wc -c < "$previous" | tr -d ' ')"
fi

log "dumper databasen i $DB_CONTAINER og krypterer til $partial"
# POSTGRES_USER og POSTGRES_DB findes allerede i containeren, så der skal ingen kodeord med.
# pipefail gør, at en fejl i pg_dump (eller docker exec) også giver fejl her, selv om age lykkes.
docker exec "$DB_CONTAINER" sh -c 'exec pg_dump -Fc -U "$POSTGRES_USER" -d "$POSTGRES_DB"' \
    | age "${age_args[@]}" -o "$partial"

size="$(wc -c < "$partial" | tr -d ' ')"
(( size >= MIN_BYTES )) || fail "den krypterede backup er kun $size bytes (under MIN_BYTES=$MIN_BYTES)"

mv -- "$partial" "$final"
partial=""
log "gemt lokalt: $final ($size bytes)"

# Behold kun de nyeste KEEP_LOCAL filer lokalt. Navnene har et UTC-tidsstempel, så de sorteres rigtigt som tekst.
find "$LOCAL_DIR" -maxdepth 1 -type f -name 'rrhub-*.dump.age' | sort | head -n "-$KEEP_LOCAL" | while read -r old; do
    rm -f -- "$old"
    log "slettet lokalt: $old"
done

# --no-check-dest: rclone tjekker ikke, om filen findes i forvejen. Så kræver uploaden kun B2-rettigheden
# writeFiles (navnet er altid nyt). Små filer (under 200 MiB) uploades i ét kald, og rclone tjekker SHA1.
log "uploader til $RCLONE_DEST/$name"
rclone --config "$RCLONE_CONFIG_FILE" copyto --no-check-dest --retries 3 --low-level-retries 10 \
    "$final" "$RCLONE_DEST/$name"

# Tjek, at filen står i listen med samme størrelse (kræver B2-rettigheden listFiles)
remote_size="$(rclone --config "$RCLONE_CONFIG_FILE" lsf --files-only --format sp --separator ' ' \
    --include "/$name" "$RCLONE_DEST" | awk 'NR == 1 { print $1 }')"
[[ "$remote_size" == "$size" ]] || fail "filen i $RCLONE_DEST har størrelsen '${remote_size:-mangler}', ikke $size"
log "uploadet og tjekket: $RCLONE_DEST/$name"

# Er databasen pludselig skrumpet meget (fx slettet ved en fejl), skal det ses. Backuppen er gemt alligevel.
if [[ -n "$previous_size" ]] && (( size * 100 < previous_size * SHRINK_LIMIT_PERCENT )); then
    fail "backuppen er $size bytes, under $SHRINK_LIMIT_PERCENT % af den forrige ($previous_size bytes). Tjek, at data ikke er slettet ved en fejl. Begge filer er gemt."
fi

log "færdig"
