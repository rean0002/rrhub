#!/bin/sh
# Laver appens ikoner (PNG og favicon.ico) ud fra SVG-kilderne i design/icons/.
# Kør fra repoets rod, når et ikon er ændret, og commit de genererede filer i src/main/resources/static/icons/:
#
#   docker run --rm -v "$PWD":/app -w /app alpine:3.20 sh scripts/generate-icons.sh
#
# Hæv også CACHE_VERSION i src/main/resources/static/sw.js, så telefonerne får de nye ikoner.
set -eu

apk add --no-cache --quiet rsvg-convert imagemagick

src=design/icons
out=src/main/resources/static/icons

png() { rsvg-convert -w "$2" -h "$2" "$src/$1" -o "$out/$3"; }

png icon-rounded.svg 192 icon-192.png
png icon-rounded.svg 512 icon-512.png
png icon.svg 512 icon-maskable-512.png
# iOS lægger selv runde hjørner på og viser gennemsigtighed som sort, så apple-touch-icon er den fulde flade
png icon.svg 180 apple-touch-icon.png
png icon-rounded.svg 32 favicon-32.png

# favicon.ico i roden med 16, 32 og 48 px
tmp=$(mktemp -d)
for size in 16 32 48; do rsvg-convert -w "$size" -h "$size" "$src/icon-rounded.svg" -o "$tmp/$size.png"; done
magick "$tmp/16.png" "$tmp/32.png" "$tmp/48.png" src/main/resources/static/favicon.ico
rm -r "$tmp"

# Ensartede filer: fjern tidsstempler og andre metadata, så samme kilde giver samme bytes
for f in "$out"/*.png; do magick "$f" -strip -define png:exclude-chunks=date,time "$f"; done
