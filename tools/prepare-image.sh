#!/bin/bash
# Rebuild on a Linux x86_64 host with a static Alpine apk-tools and a fresh staging tree.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p .work
work=$(mktemp -d "$PWD/.work/alpine.XXXXXXXX")
file=alpine-minirootfs-3.22.8-aarch64.tar.gz
curl -fLSs "https://dl-cdn.alpinelinux.org/alpine/v3.22/releases/aarch64/$file" -o "$work/base.tgz"
echo "36091efacd083c1cf5a8c837272530bff4fc72db1fbfdef559f52de0d890bca4  $work/base.tgz" | sha256sum -c -
mkdir "$work/root"
tar -xzf "$work/base.tgz" -C "$work/root"
"${APK_STATIC:-apk.static}" --root "$work/root" --arch aarch64 --no-scripts --no-chown --no-cache add \
    weston weston-backend-wayland weston-shell-desktop weston-terminal weston-clients font-dejavu wev
python3 tools/pack.py "$work/root"
