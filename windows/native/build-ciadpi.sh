#!/usr/bin/env bash
# Builds ciadpi.exe (the ByeDPI engine for Windows) from the vendored, unmodified sources in app/src/main/cpp/byedpi plus the two
# Windows-only upstream files kept next to this script (win_service.c/.h, same commit, MIT). Same recipe as upstream's
# `make windows`: C99, Winsock + mswsock. Needs x86_64-w64-mingw32-gcc (MSYS2 mingw64 gcc works too: pass CC=gcc).
# The executable also gets version information and an "asInvoker" manifest (ciadpi.rc, ciadpi.manifest) through windres: a binary
# that describes itself is treated less suspiciously by antivirus heuristics than a bare one. No packer, no obfuscation.
# Usage: native/build-ciadpi.sh <output-dir>
set -euo pipefail
here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
src="$here/../../app/src/main/cpp/byedpi"
out="${1:?usage: build-ciadpi.sh <output-dir>}"
cc="${CC:-x86_64-w64-mingw32-gcc}"
windres="${WINDRES:-${cc%gcc}windres}"
[ "$cc" = "gcc" ] && windres="${WINDRES:-windres}"
mkdir -p "$out"
# Pin check: the vendored engine must be the commit win_service.c was taken from.
grep -q "ba532298de7b28cfe854aea83d061369d13ca290" "$src/KINESCOPE_VENDOR.txt" || {
  echo "vendored ByeDPI commit changed: refresh native/win_service.c/.h from the same upstream commit first" >&2; exit 1; }
( cd "$here" && "$windres" -O coff -i ciadpi.rc -o "$out/ciadpi-res.o" )
"$cc" -D_DEFAULT_SOURCE -std=c99 -O2 -Wall -Wno-unused -Wextra -Wno-unused-parameter -I"$src" -I"$here" \
  "$src/packets.c" "$src/main.c" "$src/conev.c" "$src/proxy.c" "$src/desync.c" "$src/mpool.c" "$src/extend.c" "$here/win_service.c" "$out/ciadpi-res.o" \
  -o "$out/ciadpi.exe" -lws2_32 -lmswsock -s
rm -f "$out/ciadpi-res.o"
ls -l "$out/ciadpi.exe"
