#!/bin/bash
# Fetch the exact offline Alpine image used by Drnux 0.5.3.
set -euo pipefail
cd "$(dirname "$0")/.."
asset=app/src/main/assets/alpine.drx
sha=d50ba7bf98acaf4d93f2a588844d202d691a7e46b8b5249b329ad5924da9c5c4
check() {
    printf '%s  %s\n' "$sha" "$1" | sha256sum --check --status
}
if [[ -f "$asset" ]]; then
    if check "$asset"; then
        printf '%s\n' 'Alpine image already matches v0.5.3.'
        exit
    fi
    printf '%s\n' "The local image differs from v0.5.3. Move $asset before fetching the release image." >&2
    exit 1
fi
mkdir -p "$(dirname "$asset")"
tmp=$(mktemp "$asset.XXXXXXXX")
trap 'rm -f -- "$tmp"' EXIT
curl --fail --location --silent --show-error --retry 3 --connect-timeout 15 \
    https://github.com/c9X61Q/Drnux/releases/download/v0.5.3/alpine.drx --output "$tmp"
if ! check "$tmp"; then
    printf '%s\n' 'Alpine image checksum mismatch.' >&2
    exit 1
fi
mv -- "$tmp" "$asset"
printf '%s\n' 'Alpine image downloaded and verified.'
