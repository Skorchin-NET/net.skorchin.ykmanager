#!/usr/bin/env bash
# Writes a release version and date into site/index.html: the JSON-LD softwareVersion and
# datePublished, the hero "vX.Y released <date>" line, the "Get FobHelm vX.Y" heading and the
# SHA256SUMS file name in the verify example.
#
#   stamp-site-version.sh 2.48 2026-12-07 [site/index.html]
#
# pages.yml runs it with the latest published GitHub Release before every deploy, so the live
# site always shows the current release even if the committed file is older.
set -euo pipefail
V="${1:?version, e.g. 2.48}"
D="${2:?release date, YYYY-MM-DD}"
F="${3:-site/index.html}"
[[ "$V" =~ ^[0-9]+(\.[0-9]+)+$ ]] || { echo "bad version: $V" >&2; exit 1; }
[[ "$D" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}$ ]] || { echo "bad date: $D" >&2; exit 1; }
HUMAN=$(LC_ALL=C date -u -d "$D" '+%b %-d, %Y')   # Dec 7, 2026
sed -E -i \
  -e "s/(\"softwareVersion\": \")[^\"]*(\")/\1$V\2/" \
  -e "s/(\"datePublished\": \")[^\"]*(\")/\1$D\2/" \
  -e "s/v[0-9.]+ released [A-Z][a-z]{2} [0-9]{1,2}, [0-9]{4}/v$V released $HUMAN/" \
  -e "s/(<h2>Get FobHelm v)[0-9.]+(<\/h2>)/\1$V\2/" \
  -e "s/FobHelm-v[0-9.]+-SHA256SUMS\.txt/FobHelm-v$V-SHA256SUMS.txt/g" \
  "$F"
for want in "\"softwareVersion\": \"$V\"" "\"datePublished\": \"$D\"" "v$V released $HUMAN" "Get FobHelm v$V" "FobHelm-v$V-SHA256SUMS.txt"; do
  grep -qF "$want" "$F" || { echo "::error::$F has no '$want' after stamping; did the page layout change?" >&2; exit 1; }
done
echo "Stamped $F with v$V ($HUMAN)"
